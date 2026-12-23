package dyntabs.ai.security;

import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.enterprise.inject.spi.CDI;
import jakarta.security.enterprise.SecurityContext;

/**
 * The machinery behind {@link EasyGuardRoles#discover()}, kept out of the interface itself.
 *
 * <p>Two reasons, both about not shipping accidents in a public API.</p>
 *
 * <p><b>Fields on an interface are implicitly {@code public static final}.</b> A logger and a
 * "have we warned yet" flag declared there would become part of the published surface, and the flag
 * would be published mutable state. Here they are package-private, where they belong.</p>
 *
 * <p><b>Each container lookup is isolated in its own method.</b> EasyAI also runs in plain Java,
 * where {@code jakarta.security.enterprise} may be absent entirely. A method that merely <em>names</em>
 * a missing class is fine until something forces that name to resolve — so the touch is confined to
 * the smallest possible method, called from inside a {@code try}. If resolution fails, it fails
 * there, where it is caught, rather than at the caller's invocation site.</p>
 *
 * @since 4.1.0
 */
final class EasyGuardRolesSupport {

    static final Logger LOG = LoggerFactory.getLogger(EasyGuardRoles.class);

    /** Keeps the "no role source" warning to once per classloader instead of once per request. */
    private static final AtomicBoolean DENY_ALL_REPORTED = new AtomicBoolean(false);

    private EasyGuardRolesSupport() {
    }

    /**
     * Resolves a role source, preferring the application's own bean over the container's caller.
     *
     * @return the resolved source, or {@code null} when nothing could be resolved
     */
    static EasyGuardRoles resolve() {
        EasyGuardRoles provided = tryApplicationBean();
        if (provided != null) {
            return provided;
        }
        return tryContainerCaller();
    }

    /**
     * Logs the fail-closed warning, once.
     *
     * <p>Once per classloader rather than once per request: a guarded assistant resolves its roles on
     * every call, and a warning repeated thousands of times is a warning nobody reads.</p>
     */
    static void reportDenyAllOnce() {
        if (DENY_ALL_REPORTED.compareAndSet(false, true)) {
            LOG.warn("No role source could be resolved, so every @EasyGuard tool will be hidden and "
                    + "denied. Deploy on a Jakarta Security container, provide an EasyGuardRoles "
                    + "bean, or pass one with withRoles(...). Guarded tools fail closed on purpose.");
        }
    }

    /** @return the application's own {@code EasyGuardRoles} bean, or {@code null} if it has none */
    private static EasyGuardRoles tryApplicationBean() {
        try {
            var candidates = CDI.current().select(EasyGuardRoles.class);
            if (!candidates.isUnsatisfied() && !candidates.isAmbiguous()) {
                return candidates.get();
            }
        } catch (Exception | LinkageError e) {
            LOG.debug("No CDI container while looking for an EasyGuardRoles bean: {}", e.toString());
        }
        return null;
    }

    /** @return the container's authenticated caller, or {@code null} if there is no such container */
    private static EasyGuardRoles tryContainerCaller() {
        try {
            var candidates = CDI.current().select(SecurityContext.class);
            if (!candidates.isUnsatisfied() && !candidates.isAmbiguous()) {
                SecurityContext securityContext = candidates.get();
                return securityContext::isCallerInRole;
            }
        } catch (Exception | LinkageError e) {
            LOG.debug("No Jakarta Security caller available: {}", e.toString());
        }
        return null;
    }
}
