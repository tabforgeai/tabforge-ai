package dyntabs.ai.security;

import java.security.Principal;

import jakarta.security.enterprise.SecurityContext;

/**
 * Answers one question for {@link dyntabs.ai.annotation.EasyGuard}: does the current caller hold
 * this role?
 *
 * <p>The analogy: a doorman with a single duty. He is not handed a guest list and he does not keep
 * one — he is shown one name at a time and says yes or no. That is deliberately the smallest
 * possible question, because it is the only one every identity system can answer.</p>
 *
 * <h2>Why one role at a time, and not a set of roles</h2>
 *
 * <p>The obvious shape would be {@code Set<String> callerRoles()}. It was rejected on evidence.
 * Several real sources cannot produce a complete set: {@code HttpServletRequest.isUserInRole} and
 * {@code ExternalContext.isUserInRole} answer per role and nothing else, and an application that
 * wraps them ends up hardcoding a list of "known roles" and testing them one by one — which is
 * precisely the workaround this project's own demo had to write.</p>
 *
 * <p>And a complete set is never needed. {@code @EasyGuard} declares which roles matter; the only
 * question worth asking is whether the caller holds one of those.</p>
 *
 * <h2>How an application supplies one</h2>
 *
 * <p>Usually it does not have to — {@link #discover()} finds the Jakarta Security caller on its own.
 * Supply one when the application authenticates some other way, or in a test:</p>
 *
 * <pre>{@code
 * // a caller who is an agent and nothing else
 * EasyGuardRoles agent = role -> role.equals("AGENT");
 *
 * Conversation chat = EasyAI.chat()
 *         .withTools(orderService)
 *         .withRoles(agent)
 *         .build();
 * }</pre>
 *
 * <h2>Fail closed, and say so</h2>
 *
 * <p>When no role source can be resolved at all, {@link #discover()} returns {@link #denyAll()} and
 * logs a warning once. A guard that cannot establish who is calling must hide the guarded tools, not
 * offer them: the failure mode of a security check is denial, never permission.</p>
 *
 * @see dyntabs.ai.annotation.EasyGuard
 * @since 4.1.0
 */
@FunctionalInterface
public interface EasyGuardRoles {

    /**
     * Reports whether the current caller holds the given role.
     *
     * @param role a role name exactly as {@code @EasyGuard} spells it
     * @return {@code true} if the caller holds it
     */
    boolean callerHasRole(String role);

    /**
     * Returns the caller's name, for the record of what a guarded tool was used for.
     *
     * <p>Deliberately a <b>default</b> method returning {@code null}, so that every existing lambda
     * stays a valid {@code EasyGuardRoles} and this interface stays functional. A role source that
     * knows the identity — {@link #fromSecurityContext(SecurityContext)} does — overrides it, and the
     * name then rides on {@code Phase.GUARD} events.</p>
     *
     * <p>The gate never needs this to decide anything. Authorization asks <em>which roles</em>;
     * only the record asks <em>who</em>. Keeping them separate means a role source that cannot or
     * will not reveal an identity still gates perfectly well.</p>
     *
     * @return the caller's name, or {@code null} when this source does not know it
     * @since 4.1.0
     */
    default String callerName() {
        return null;
    }

    /**
     * A role source that holds nothing — every guarded tool is hidden and every guarded call denied.
     *
     * <p>This is the fallback, not a placeholder. It is what "we could not establish who is calling"
     * has to mean.</p>
     *
     * @return a role source that answers {@code false} to everything
     */
    static EasyGuardRoles denyAll() {
        return role -> false;
    }

    /**
     * A role source backed by the container's authenticated caller.
     *
     * @param securityContext the Jakarta Security context to ask
     * @return a role source delegating to {@code securityContext.isCallerInRole(role)}
     */
    static EasyGuardRoles fromSecurityContext(SecurityContext securityContext) {
        return new EasyGuardRoles() {

            @Override
            public boolean callerHasRole(String role) {
                return securityContext.isCallerInRole(role);
            }

            @Override
            public String callerName() {
                Principal principal = securityContext.getCallerPrincipal();
                return principal != null ? principal.getName() : null;
            }
        };
    }

    /**
     * Finds a role source without the application configuring anything, in this order:
     *
     * <ol>
     *   <li>an {@code EasyGuardRoles} bean the application provides, if there is one;</li>
     *   <li>otherwise the container's {@link SecurityContext};</li>
     *   <li>otherwise {@link #denyAll()}, with one warning.</li>
     * </ol>
     *
     * <p>Programmatic lookup rather than injection is deliberate. Shipping a default implementation
     * as a bean would make it a bean in every application carrying this jar, and an application that
     * supplies its own would then fail to deploy with an ambiguous-dependency error. Looking the
     * application's bean up first, and falling back outside the bean graph, avoids that entirely.</p>
     *
     * <p>Safe outside a container too: EasyAI runs in plain Java and in unit tests, where
     * {@code CDI.current()} throws and {@code jakarta.security.enterprise} may be absent. Both are
     * treated as "no role source" — which is why the fallback denies rather than permits.</p>
     *
     * @return the resolved role source, never {@code null}
     */
    static EasyGuardRoles discover() {
        EasyGuardRoles resolved = EasyGuardRolesSupport.resolve();
        if (resolved != null) {
            return resolved;
        }
        EasyGuardRolesSupport.reportDenyAllOnce();
        return denyAll();
    }
}
