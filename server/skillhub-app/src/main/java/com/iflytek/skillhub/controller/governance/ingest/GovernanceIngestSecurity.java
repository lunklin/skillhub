package com.iflytek.skillhub.controller.governance.ingest;

import com.iflytek.skillhub.auth.policy.RouteSecurityPolicyRegistry;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceSource.Credential;
import com.iflytek.skillhub.service.governance.ingest.GovernanceIngestSettings;
import com.iflytek.skillhub.service.governance.ingest.GovernanceReceiver;
import com.iflytek.skillhub.service.governance.ingest.SourceToken;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

import static com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure.Reason.*;

@Configuration(proxyBeanMethods = false)
class GovernanceIngestSecurity {
    static final String PATH = RouteSecurityPolicyRegistry.GOVERNANCE_EVENT_INGEST_PATH;
    private static final String SCOPE = "governance:run:ingest";

    @Bean
    @Order(-2)
    SecurityFilterChain governanceIngestFilterChain(HttpSecurity http, GovernanceReceiver receiver,
                                                   GovernanceIngestSettings settings, GovernanceHttpErrors errors) throws Exception {
        return http.securityMatcher(request -> RouteSecurityPolicyRegistry.isGovernanceEventIngest(
                        request.getMethod(), RouteSecurityPolicyRegistry.requestPath(request)))
                .csrf(csrf -> csrf.disable())
                .logout(logout -> logout.disable())
                .requestCache(cache -> cache.disable())
                .securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().hasAuthority(SCOPE))
                .exceptionHandling(exception -> exception.authenticationEntryPoint((request, response, error) ->
                        errors.write(response, UNAUTHENTICATED.failure())))
                .addFilterBefore(new SourceCredentialFilter(receiver, settings, errors), UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    record SourceIdentity(Credential credential, String hash) {
        @Override
        public String toString() {
            return "Governance source identity";
        }
    }

    private static final class SourceCredentialFilter extends OncePerRequestFilter {
        private final GovernanceReceiver receiver;
        private final GovernanceIngestSettings settings;
        private final GovernanceHttpErrors errors;

        private SourceCredentialFilter(GovernanceReceiver receiver, GovernanceIngestSettings settings,
                                       GovernanceHttpErrors errors) {
            this.receiver = receiver;
            this.settings = settings;
            this.errors = errors;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            Credential candidate = null;
            String hash;
            try {
                if (!settings.ingest().enabled()) {
                    throw INGEST_DISABLED.failure();
                }
                hash = bearerHash(request);
                candidate = receiver.identify(hash);
                receiver.preflight(candidate);
                GovernanceJson.requireJson(request, settings.ingest().maxBodyBytes());
            } catch (GovernanceFailure error) {
                long sourceKey = candidate == null ? 0 : candidate.sourceKey();
                errors.recordRejection(sourceKey, error);
                errors.write(response, error);
                return;
            } catch (DataAccessException error) {
                var failure = TEMPORARY_UNAVAILABLE.failure();
                errors.recordRejection(candidate == null ? 0 : candidate.sourceKey(), failure);
                errors.write(response, failure);
                return;
            }
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    new SourceIdentity(candidate, hash), null, List.of(new SimpleGrantedAuthority(SCOPE))));
            SecurityContextHolder.setContext(context);
            // The ordinary auth filters can also be registered as servlet filters. The
            // machine bearer is consumed here, and downstream filters cannot load a session.
            chain.doFilter(new SourceRequest(request), response);
        }

        private static String bearerHash(HttpServletRequest request) {
            var headers = request.getHeaders(HttpHeaders.AUTHORIZATION);
            if (headers == null || !headers.hasMoreElements()) {
                throw UNAUTHENTICATED.failure();
            }
            String value = headers.nextElement();
            if (headers.hasMoreElements() || value.length() != 54 || !value.regionMatches(true, 0, "Bearer ", 0, 7)) {
                throw UNAUTHENTICATED.failure();
            }
            String secret = value.substring(7);
            if (!SourceToken.validFormat(secret)) {
                throw UNAUTHENTICATED.failure();
            }
            return SourceToken.hash(secret);
        }
    }

    private static final class SourceRequest extends HttpServletRequestWrapper {
        private SourceRequest(HttpServletRequest request) {
            super(request);
        }

        @Override
        public String getHeader(String name) {
            return HttpHeaders.AUTHORIZATION.equalsIgnoreCase(name) ? null : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            return HttpHeaders.AUTHORIZATION.equalsIgnoreCase(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            return Collections.enumeration(Collections.list(super.getHeaderNames()).stream()
                    .filter(name -> !HttpHeaders.AUTHORIZATION.equalsIgnoreCase(name)).toList());
        }

        @Override
        public HttpSession getSession(boolean create) {
            if (create) {
                throw new IllegalStateException("Governance intake is stateless");
            }
            return null;
        }

        @Override
        public HttpSession getSession() {
            return getSession(true);
        }
    }
}
