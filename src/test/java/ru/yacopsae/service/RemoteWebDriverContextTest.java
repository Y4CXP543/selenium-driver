package ru.yacopsae.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openqa.selenium.remote.RemoteWebDriver;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RemoteWebDriverContextTest {

    @Mock
    private MitmProxyClient mitmProxyClient;

    @InjectMocks
    private RemoteWebDriverContext remoteWebDriverContext;

    @Test
    void testGetDriver_WhenExists() {
        var driverId = UUID.randomUUID();
        var mockDriver = mock(RemoteWebDriver.class);
        var mockSessionId = UUID.randomUUID();

        remoteWebDriverContext.putDriver(
                driverId,
                mockDriver,
                mockSessionId
        );

        assertEquals(mockDriver, remoteWebDriverContext.getDriver(driverId));
    }

    @Test
    void testGetDriver_WhenNotFound() {
        var driverId = UUID.randomUUID();

        assertThrows(IllegalArgumentException.class, () -> {
            remoteWebDriverContext.getDriver(driverId);
        });
    }

    @Test
    void testGetProxy_WhenExists() {
        var driverId = UUID.randomUUID();
        var mockSessionId = UUID.randomUUID();

        remoteWebDriverContext.putDriver(
                driverId,
                mock(RemoteWebDriver.class),
                mockSessionId
        );

        assertEquals(mockSessionId, remoteWebDriverContext.getProxy(driverId));
    }

    @Test
    void testGetProxy_WhenNotFound() {
        var driverId = UUID.randomUUID();

        assertThrows(IllegalArgumentException.class, () -> {
            remoteWebDriverContext.getProxy(driverId);
        });
    }
}
