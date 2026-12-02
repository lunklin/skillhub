package com.iflytek.skillhub.config;

import com.iflytek.skillhub.auth.policy.RouteSecurityPolicyRegistry;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.auth.token.ApiTokenAuthenticationFilter;
import com.iflytek.skillhub.domain.skill.service.ManagedSkillSubmission;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Limits the dedicated author account's write operations, including session credentials. */
@Configuration
public class ManagedSkillSubmissionWebConfig implements WebMvcConfigurer {
    private final ObjectProvider<ManagedSkillSubmission> submissions;

    public ManagedSkillSubmissionWebConfig(ObjectProvider<ManagedSkillSubmission> submissions) {
        this.submissions = submissions;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        ManagedSkillSubmission submission = submissions.getIfAvailable();
        if (submission == null) {
            return;
        }
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                var authentication = SecurityContextHolder.getContext().getAuthentication();
                if (authentication == null || !(authentication.getPrincipal() instanceof PlatformPrincipal principal)
                        || !submission.dedicatedAuthor(principal.userId())) {
                    return true;
                }
                String method = request.getMethod();
                if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)) {
                    return true;
                }
                Long tokenId = (Long) request.getAttribute(ApiTokenAuthenticationFilter.AUTHENTICATED_TOKEN_ID);
                if ("POST".equals(method) && submission.allowsRoute(
                        RouteSecurityPolicyRegistry.requestPath(request), tokenId)) {
                    return true;
                }
                throw ManagedSkillSubmission.denied();
            }
        });
    }
}
