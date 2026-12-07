package com.microclinicplus.api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class AuthControllerCookieTest {

    @Test
    void productionRefreshCookieIsSecureHttpOnlyAndStrict() {
        AuthService authService = mock(AuthService.class);
        when(authService.login(any(), any(), any())).thenReturn(new AuthService.AuthSession(
                new AuthResponse(false, "access-token", null, 900, "ROLE_RECEPCAO", "Recepção"),
                "refresh-token"));
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("prod");
        AuthController controller = new AuthController(authService, true, environment);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("User-Agent", "Micro-ClinicPlus test");
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.login(
                new LoginRequest("reception@example.test", "safe-password", Role.ROLE_RECEPCAO),
                request,
                response);

        assertThat(response.getHeader("Set-Cookie"))
                .contains("refresh_token=refresh-token")
                .contains("Path=/api/v1/auth")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Strict")
                .contains("Max-Age=28800");
    }

    @Test
    void logoutExpiresRefreshCookieWithTheSameSecurityAttributes() {
        AuthService authService = mock(AuthService.class);
        AuthController controller = new AuthController(authService, true, new MockEnvironment());
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.logout("refresh-token", response);

        assertThat(response.getHeader("Set-Cookie"))
                .contains("refresh_token=")
                .contains("Path=/api/v1/auth")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Strict")
                .contains("Max-Age=0");
    }

    @Test
    void productionProfilesCannotStartWithoutSecureCookies() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("production");

        assertThatThrownBy(() -> new AuthController(mock(AuthService.class), false, environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SECURE_COOKIES=true");
    }
}
