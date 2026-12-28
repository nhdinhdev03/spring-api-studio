package io.github.nhdinhdev03.apistudio.autoconfigure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionMessage;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

import java.util.Arrays;
import java.util.List;

/**
 * Evaluates whether Spring API Studio may auto-configure in the current environment.
 * Blocks activation automatically when an active profile matches {@code spring.api-studio.blocked-profiles}
 * (defaults to {@code prod, production, prd}) unless {@code spring.api-studio.allow-in-production=true}.
 */
public class OnApiStudioEnabledCondition extends SpringBootCondition {

    private static final Logger log = LoggerFactory.getLogger(OnApiStudioEnabledCondition.class);

    private static final List<String> DEFAULT_BLOCKED_PROFILES = List.of("prod", "production", "prd");

    @Override
    public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
        ConditionMessage.Builder message = ConditionMessage.forCondition(ConditionalOnApiStudioEnabled.class);
        Environment environment = context.getEnvironment();
        Binder binder = Binder.get(environment);

        boolean enabled = binder.bind("spring.api-studio.enabled", Boolean.class).orElse(Boolean.TRUE);
        if (!enabled) {
            return ConditionOutcome.noMatch(message.because("spring.api-studio.enabled is false"));
        }

        List<String> blockedProfiles = binder
                .bind("spring.api-studio.blocked-profiles", Bindable.listOf(String.class))
                .orElse(DEFAULT_BLOCKED_PROFILES);
        boolean allowInProduction = binder
                .bind("spring.api-studio.allow-in-production", Boolean.class)
                .orElse(Boolean.FALSE);

        String[] activeProfiles = environment.getActiveProfiles();
        if (ApiStudioProperties.isBlockedProfile(activeProfiles, blockedProfiles) && !allowInProduction) {
            String activeText = Arrays.toString(activeProfiles);
            log.warn(
                    "Spring API Studio disabled because active profile(s) {} match blocked profiles {}. "
                            + "Set spring.api-studio.allow-in-production=true to override.",
                    activeText,
                    blockedProfiles
            );
            return ConditionOutcome.noMatch(
                    message.because("active profile(s) " + activeText + " match blocked profiles " + blockedProfiles
                            + " and spring.api-studio.allow-in-production is false")
            );
        }

        return ConditionOutcome.match(message.because("enabled and not blocked by active profiles"));
    }
}
