package com.microclinicplus.api.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.DefaultCsrfToken;

class SecurityConfigCookieTest {

    @Test
    void productionCsrfCookieIsSecureStrictAndReadableBySpa() {
        CookieCsrfTokenRepository repository = new SecurityConfig().csrfTokenRepository(true);
        MockHttpServletResponse response = new MockHttpServletResponse();
        DefaultCsrfToken token = new DefaultCsrfToken("X-XSRF-TOKEN", "_csrf", "csrf-token");

        repository.saveToken(token, new MockHttpServletRequest(), response);

        var cookie = response.getCookie("XSRF-TOKEN");
        assertThat(cookie.getSecure()).isTrue();
        assertThat(cookie.isHttpOnly()).isFalse();
        assertThat(cookie.getAttribute("SameSite")).isEqualTo("Strict");
    }
}
