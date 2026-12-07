package com.microclinicplus.api.auth;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;

import com.microclinicplus.api.config.ApiProblemWriter;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final AccessTokenService accessTokens;
    private final ApiProblemWriter problemWriter;

    public JwtAuthenticationFilter(AccessTokenService accessTokens, ApiProblemWriter problemWriter) {
        this.accessTokens = accessTokens;
        this.problemWriter = problemWriter;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization != null && authorization.startsWith("Bearer ")) {
            try {
                Claims claims = accessTokens.verifyAccessToken(authorization.substring(7));
                String email = claims.getSubject();
                String role = claims.get("role", String.class);
                if (email == null || role == null) {
                    throw new JwtException("Required claims are missing");
                }
                Role.valueOf(role);
                var authentication = new UsernamePasswordAuthenticationToken(
                        email,
                        null,
                        List.of(new SimpleGrantedAuthority(role)));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (JwtException | IllegalArgumentException exception) {
                SecurityContextHolder.clearContext();
                problemWriter.write(
                        request,
                        response,
                        HttpStatus.UNAUTHORIZED,
                        "Token de acesso inválido",
                        "O token de acesso é inválido ou expirou. Faça login novamente.");
                return;
            }
        }

        filterChain.doFilter(request, response);
    }
}
