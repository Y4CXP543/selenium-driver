package ru.yacopsae.service;

import com.humancursor.web.WebCursor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.map.MultiKeyMap;
import org.openqa.selenium.By;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.firefox.HasFullPageScreenshot;
import org.openqa.selenium.remote.Command;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.openqa.selenium.remote.RemoteWebElement;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import ru.yacopsae.common.mapper.UtilityMapper;
import ru.yacopsae.common.model.response.DebugInfo;
import ru.yacopsae.common.model.response.ExecuteTaskResponse;
import ru.yacopsae.common.model.response.cookie.DefaultSessionPackage;
import ru.yacopsae.common.model.task.Task;
import ru.yacopsae.model.mapper.CookiesMapper;
import ru.yacopsae.protobuf.BrowserDefinition;
import ru.yacopsae.service.mitm.MitmProxyClient;
import ru.yacopsae.service.webdriver.WebDriverFactory;
import ru.yacopsae.util.WebDriverHelper;

import java.io.IOException;
import java.time.ZoneId;
import java.util.*;

@Slf4j
@Service("customTaskExecutor")
public class TaskExecutor {

    private final MitmProxyClient mitmProxyClient;
    private final ActionExecutorResolver actionExecutor;
    private final RemoteWebDriverContext remoteWebDriverContext;
    private final RemoteWebDriverFactory remoteWebDriverFactory;
    private final CookiesMapper cookiesMapper;
    private final UtilityMapper utilityMapper;

    private final MultiKeyMap<String, WebDriverFactory> platformBrowserDriverMultimap;

    public TaskExecutor(MitmProxyClient mitmProxyClient,
                        ActionExecutorResolver actionExecutor,
                        RemoteWebDriverContext remoteWebDriverContext,
                        RemoteWebDriverFactory remoteWebDriverFactory,
                        CookiesMapper cookiesMapper,
                        UtilityMapper utilityMapper,
                        List<WebDriverFactory> webDriverFactories) {
        this.mitmProxyClient = mitmProxyClient;
        this.actionExecutor = actionExecutor;
        this.remoteWebDriverContext = remoteWebDriverContext;
        this.remoteWebDriverFactory = remoteWebDriverFactory;
        this.cookiesMapper = cookiesMapper;
        this.utilityMapper = utilityMapper;
        this.platformBrowserDriverMultimap = new MultiKeyMap<>();
        webDriverFactories.forEach(webDriverFactory -> this.platformBrowserDriverMultimap
                .put(webDriverFactory.platformName().toString().toUpperCase(),
                        webDriverFactory.browserName().toUpperCase(),
                        webDriverFactory)
        );
    }

    private RemoteWebDriver getWebDriverOrCreate(BrowserDefinition browserDefinition,
                                                  DefaultTaskContext.DefaultTaskContextBuilder contextBuilder) {
        if (browserDefinition.hasBrowserId()) {
            var driverId = UUID.fromString(browserDefinition.getBrowserId());
            return remoteWebDriverContext.getDriver(driverId);
        }
        var params = utilityMapper.mapBrowserParams(browserDefinition.getParams());
        var mitmConf = params.getMitmConf();
        var mitmProxy = remoteWebDriverFactory.createSeleniumProxy(mitmConf);

        var browserName = params.getBrowserName()
                .getName()
                .toUpperCase();
        var platformName = params.getPlatformName()
                .getName()
                .toUpperCase();

        var webDriverFactory = platformBrowserDriverMultimap.get(platformName, browserName);

        var options = webDriverFactory.createOptions(
                mitmProxy.getSeleniumProxy()
        );
        var browserId = UUID.randomUUID();

        var zoneId = StringUtils.hasText(params.getTimezone()) ? ZoneId.of(params.getTimezone()) : null;
        var locale = StringUtils.hasText(params.getLocale()) ? Locale.forLanguageTag(params.getLocale()) : null;

        var driver = webDriverFactory.createDriver(options, zoneId, locale);
        remoteWebDriverContext.putDriver(browserId, driver,
                mitmProxy.getProxySessionId());
        contextBuilder.proxySessionId(mitmProxy
                .getProxySessionId().toString());
        contextBuilder.browserId(browserId.toString());

        return driver;
    }

    public ExecuteTaskResponse execute(BrowserDefinition browserDefinition, Task task, UUID taskId) {
        return execute(browserDefinition, task, taskId, null);
    }

    public ExecuteTaskResponse execute(BrowserDefinition browserDefinition, Task task, UUID taskId, List<DefaultSessionPackage> mockedPackages) {
        var inputCookies = task.getCookies();

        var browserId = browserDefinition.hasBrowserId() ? UUID.fromString(browserDefinition.getBrowserId()) : null;
        if (browserId == null && !browserDefinition.hasParams()) {
            throw new IllegalArgumentException("browserDefinition must have either browserId or params");
        }

        var contextBuilder = DefaultTaskContext.builder()
                .nervousMouse(task.isNervousMouse())
                .taskId(taskId)
                .globalFallback(task.getFallback());

        var webDriver = getWebDriverOrCreate(browserDefinition, contextBuilder);
        var browserId = contextBuilder.browserId();

        if (Objects.nonNull(inputCookies)) {
            var manage = webDriver.manage();
            for (var inputCookie : inputCookies) {
                manage.addCookie(
                        cookiesMapper.map(inputCookie)
                );
            }
        }

        log.info("Executing task: {}", task.getName());

        var evaluationCtx = new StandardEvaluationContext(webDriver);

        var webCursor = new WebCursor(webDriver);

        var context = contextBuilder
                .webCursor(webCursor)
                .driver(webDriver)
                .evaluationContext(evaluationCtx)
                .build();

        if (task.isNervousMouse()) {
            webCursor.startNervousMode();
        }

        var executeResult = actionExecutor.executeActions(
                task.getActions(),
                context
        );

        var isOk = executeResult.isSuccess();
        var exceptions = executeResult.getExceptions();

        log.info("{} task: {}", task.getName(), isOk ? "Finished" : "Failed");

        var returnOptions = task.getReturnOptions();
        var spelOptions = returnOptions.getSpelOption();
        var returnVariables = new ArrayList<String>();

        if (Objects.nonNull(returnOptions.getReturnVariables())) {
            returnVariables.addAll(
                    returnOptions.getReturnVariables().keys
            );
        }

        for (var action : task.getActions()) {
            if (action.getSaveAs() != null) {
                returnVariables.add(
                        action.getSaveAs().getVariable()
                );
            }
        }

        var response = ExecuteTaskResponse.newBuilder();

        if (returnOptions.isIncludeDebugInfo()) {
            var capabilities = WebDriverHelper
                    .mapCapabilities(webDriver);
            response.setDebugInfo(DebugInfo.newBuilder()
                    .setCapabilities(capabilities)
                    .build());
        }

        if (returnOptions.isIncludeHtml()) {
            var source = webDriver.getPageSource();
            response.setPageSource(source);
        }

        if (returnOptions.isIncludeScreenshot()) {
            byte[] bytes;
            if (webDriver instanceof HasFullPageScreenshot hfps) {
                bytes = hfps
                        .getFullPageScreenshotAs(OutputType.BYTES);
            } else {
                bytes = webDriver.getScreenshotAs(OutputType.BYTES);
            }
            response.setScreenshot(bytes);
        }

        if (returnOptions.isIncludeShadowRoot()) {
            var sessionId = webDriver.getSessionId();
            var executor = webDriver.getCommandExecutor();
            var id = ((RemoteWebElement) webDriver
                    .findElement(By.id("shadow-root")))
                    .getId();
            Command command = new Command(sessionId, "GetClosedShadowRoot", Map.of(
                    "id",
                    id
            ));
            try {
                var result = executor.execute(command);
                var value = result.getValue();
                response.setDeepSource(String.valueOf(value));
            } catch (IOException exception) {
                log.error("ERROR while execute deep source.");
            }
        }

        if (returnOptions.isIncludeHar()
                || returnOptions.isIncludeCookie()) {
            if (mockedPackages != null) {
                response.setSessionPackages(mockedPackages);
            } else {
                var proxySessionId = remoteWebDriverContext.getProxy(UUID.fromString(browserId));
                var packages = mitmProxyClient.getSessionPackages(
                        proxySessionId.toString()
                );
                response.setSessionPackages(List.of(packages));
            }
        }

        var proxySessionId = remoteWebDriverContext.getProxy(UUID.fromString(browserId));
        //TODO: make configurable
        mitmProxyClient.cleanSessionPackages(
                proxySessionId.toString()
        );

        var variables = new HashMap<String, Object>();
        if (!CollectionUtils.isEmpty(spelOptions)) {
            for (var spelOption : spelOptions) {
                var spel = spelOption.getSpel();
                var spelReturnVariable = spelOption.getSpelReturnVariable();
                ExpressionParser parser = new SpelExpressionParser();
                var exp = parser.parseExpression(spel);
                var spelResult = exp.getValue(evaluationCtx);
                variables.put(spelReturnVariable,
                        String.valueOf(spelResult));
            }
        }

        for (var variableKey : returnVariables) {
            var variableValue = (String) evaluationCtx.lookupVariable(variableKey);
            variables.put(variableKey, variableValue);
        }

        var doNotClose = task.isDoNotClose();

        if (!doNotClose) {
            remoteWebDriverContext.closeDriver(UUID.fromString(browserId));
        }

        return response
                .setOk(isOk)
                .setExceptionInfo(utilityMapper.mapExceptionInfos(exceptions))
                .setVariables(variables)
                .build();
    }
}
