package ru.yacopsae.service;

import com.humancursor.web.WebCursor;
import lombok.Builder;
import lombok.Getter;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import ru.yacopsae.common.model.task.CallbackRequest;
import ru.yacopsae.common.model.task.Fallback;

import java.util.Map;
import java.util.UUID;

@Getter
@Builder
public class DefaultTaskContext implements TaskContext {

    private UUID taskId;

    private boolean nervousMouse;

    private RemoteWebDriver driver;

    private Fallback globalFallback;

    private CallbackRequest globalCallbackRequest;

    private StandardEvaluationContext evaluationContext;

    private String proxySessionId;

    private String browserId;

    private WebCursor webCursor;

    @Override
    public void putVariable(String key, Object value) {
        evaluationContext.setVariable(key, value);
    }
    @Override
    public void putVariables(Map<String, Object> variables) {
        evaluationContext.setVariables(variables);
    }
}
