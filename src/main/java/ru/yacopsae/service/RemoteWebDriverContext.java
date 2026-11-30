package ru.yacopsae.service;

import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.springframework.stereotype.Service;
import ru.yacopsae.service.mitm.MitmProxyClient;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class RemoteWebDriverContext {

    private final MitmProxyClient mitmProxyClient;
    private final ConcurrentHashMap<UUID, DriverMobProxyWrapper> DRIVERS_PROXY_MAP = new ConcurrentHashMap<>();

    public RemoteWebDriver getDriver(UUID driverId) {
        var wrapper = DRIVERS_PROXY_MAP.get(driverId);
        if (wrapper == null) {
            throw new IllegalArgumentException("Driver not found for id: " + driverId);
        }
        return wrapper.driver;
    }

    public UUID getProxy(UUID driverId) {
        var wrapper = DRIVERS_PROXY_MAP.get(driverId);
        if (wrapper == null) {
            throw new IllegalArgumentException("Driver not found for id: " + driverId);
        }
        return wrapper.proxySessionId();
    }

    public void putDriver(UUID driverId,
                          RemoteWebDriver driver,
                          UUID proxySessionId) {
        DRIVERS_PROXY_MAP.put(driverId, DriverMobProxyWrapper
                .builder()
                .driver(driver)
                .proxySessionId(proxySessionId)
                .build());
    }

    public boolean closeDriver(UUID driverId) {
        if (!DRIVERS_PROXY_MAP.containsKey(driverId)) {
            return false;
        } else {
            try {
                var wrapper = DRIVERS_PROXY_MAP.get(driverId);
                wrapper.driver.quit();
                mitmProxyClient.deleteSession(
                        wrapper.proxySessionId.toString()
                );
                DRIVERS_PROXY_MAP.remove(driverId);
                return true;
            } catch (Exception e) {
                log.error("ERROR", e);
                return false;
            }
        }
    }

    @Builder
    private record DriverMobProxyWrapper(RemoteWebDriver driver, UUID proxySessionId) {
    }
}
