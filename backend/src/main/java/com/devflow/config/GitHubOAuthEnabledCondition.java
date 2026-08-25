package com.devflow.config;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

/**
 * Matches only when a real GitHub OAuth app has been configured.
 *
 * <p>{@code @ConditionalOnProperty} cannot express this: the properties are always
 * *present* - {@code application.yml} declares them with an empty default so the
 * app starts without any credentials - and an empty string counts as present. What
 * matters is whether they have a value.
 *
 * <p>Without this, demo mode would register an OAuth2 login filter chain pointing
 * at a client with a blank id, and the first attempt to sign in with GitHub would
 * fail somewhere deep inside Spring Security instead of the button simply not
 * being offered.
 */
public class GitHubOAuthEnabledCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        return StringUtils.hasText(context.getEnvironment().getProperty("devflow.github.client-id"))
                && StringUtils.hasText(context.getEnvironment().getProperty("devflow.github.client-secret"));
    }
}
