package dyntabs.ai.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.annotation.ElementType;
import java.lang.annotation.RetentionPolicy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dyntabs.ai.annotation.EasyGuard;
import jakarta.security.enterprise.SecurityContext;

/**
 * Covers the role source behind {@code @EasyGuard}.
 *
 * <p>The test that matters most is {@link #discoverOutsideAContainerDeniesEverything()}: these tests
 * run in plain Java with no CDI container, which is exactly the situation the fail-closed path exists
 * for. A security check whose fallback is "allow" is worse than no check at all, so the fallback is
 * asserted rather than assumed.</p>
 */
@DisplayName("EasyGuardRoles")
class EasyGuardRolesTest {

    @Test
    @DisplayName("denyAll answers false to every role, including odd input")
    void denyAllDeniesEverything() {
        EasyGuardRoles roles = EasyGuardRoles.denyAll();

        assertThat(roles.callerHasRole("FINANCE_MANAGER")).isFalse();
        assertThat(roles.callerHasRole("AGENT")).isFalse();
        assertThat(roles.callerHasRole("")).isFalse();
        assertThat(roles.callerHasRole(null)).isFalse();
    }

    @Test
    @DisplayName("fromSecurityContext asks the container, role by role")
    void fromSecurityContextDelegates() {
        SecurityContext container = mock(SecurityContext.class);
        when(container.isCallerInRole("AGENT")).thenReturn(true);
        when(container.isCallerInRole("FINANCE_MANAGER")).thenReturn(false);

        EasyGuardRoles roles = EasyGuardRoles.fromSecurityContext(container);

        assertThat(roles.callerHasRole("AGENT")).isTrue();
        assertThat(roles.callerHasRole("FINANCE_MANAGER")).isFalse();
    }

    @Test
    @DisplayName("discover() outside a container denies everything rather than permitting it")
    void discoverOutsideAContainerDeniesEverything() {
        EasyGuardRoles roles = EasyGuardRoles.discover();

        assertThat(roles).isNotNull();
        assertThat(roles.callerHasRole("FINANCE_MANAGER")).isFalse();
        assertThat(roles.callerHasRole("AGENT")).isFalse();
    }

    @Test
    @DisplayName("discover() never returns null, so no caller has to null-check a security decision")
    void discoverNeverReturnsNull() {
        assertThat(EasyGuardRoles.discover()).isNotNull();
        assertThat(EasyGuardRoles.discover()).isNotNull();
    }

    @Test
    @DisplayName("it is a functional interface, so a test or an app can pass a lambda")
    void isUsableAsALambda() {
        EasyGuardRoles agent = role -> "AGENT".equals(role);

        assertThat(agent.callerHasRole("AGENT")).isTrue();
        assertThat(agent.callerHasRole("FINANCE_MANAGER")).isFalse();
    }

    // --- the annotation that drives all of this ---

    @Test
    @DisplayName("@EasyGuard is readable at runtime, on methods, which is what the filter needs")
    void annotationIsRuntimeVisibleOnMethods() {
        assertThat(EasyGuard.class.getAnnotation(java.lang.annotation.Retention.class).value())
                .isEqualTo(RetentionPolicy.RUNTIME);
        assertThat(EasyGuard.class.getAnnotation(java.lang.annotation.Target.class).value())
                .containsExactly(ElementType.METHOD);
    }

    @Test
    @DisplayName("@EasyGuard carries the declared roles through to reflection")
    void annotationCarriesItsRoles() throws Exception {
        EasyGuard guard = Guarded.class.getDeclaredMethod("issueCreditNote")
                .getAnnotation(EasyGuard.class);

        assertThat(guard).isNotNull();
        assertThat(guard.roles()).containsExactly("FINANCE_MANAGER", "AUDITOR");
    }

    /** A stand-in for an application's business bean. */
    static class Guarded {
        @EasyGuard(roles = { "FINANCE_MANAGER", "AUDITOR" })
        public void issueCreditNote() {
        }
    }
}
