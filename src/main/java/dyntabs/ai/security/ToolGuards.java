package dyntabs.ai.security;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.service.tool.ToolExecutor;
import dev.langchain4j.service.tool.ToolProvider;
import dev.langchain4j.service.tool.ToolProviderResult;

import dyntabs.ai.annotation.EasyGuard;
import dyntabs.ai.assistant.ToolMethod;

/**
 * The first half of {@code @EasyGuard}: deciding which guarded tools a caller is shown at all.
 *
 * <p>The analogy: the cabinet, as opposed to the guard at the door. {@link RoleGate} is the guard —
 * it refuses a call that should not happen. This is the cabinet, which makes the tool not appear on
 * the wall in the first place. The difference matters because refusing late still tells the user
 * that a capability exists and what it is called.</p>
 *
 * <h2>Why this is shared rather than written twice</h2>
 *
 * <p>Both {@code AssistantBuilder} and {@code AgentBuilder} register tools, and both must guard them
 * the same way. A security filter implemented twice is a security filter that drifts: one copy gains
 * a fix, the other keeps the bug, and nobody notices until a tool shows up where it should not.
 * There is one copy, and both builders call it.</p>
 *
 * @see dyntabs.ai.annotation.EasyGuard
 * @see RoleGate
 * @since 4.1.0
 */
public final class ToolGuards {

    private ToolGuards() {
    }

    /**
     * Reads the roles off an {@code @EasyGuard} and refuses an empty list.
     *
     * <p>An empty {@code roles = {}} is rejected rather than read as "everyone". A guard that guards
     * nothing is far likelier to be a mistake — a placeholder someone meant to fill in — than an
     * intention, and the consequence of that mistake is a sensitive tool silently open to all.
     * Failing the build is the cheap moment to discover it.</p>
     *
     * @param guard the annotation found on the method
     * @param tm    the tool method, named in the error so the fix is obvious
     * @return the required roles, insertion order preserved for a readable denial message
     * @throws IllegalStateException if the annotation declares no usable role
     */
    public static Set<String> requiredRoles(EasyGuard guard, ToolMethod tm) {
        Set<String> roles = new LinkedHashSet<>();
        for (String role : guard.roles()) {
            if (role != null && !role.isBlank()) {
                roles.add(role);
            }
        }
        if (roles.isEmpty()) {
            throw new IllegalStateException("@EasyGuard on "
                    + tm.method().getDeclaringClass().getName() + "." + tm.method().getName()
                    + " declares no roles. Name at least one role, or remove the annotation — an"
                    + " empty guard is not read as 'everyone', because that is almost never what it"
                    + " means.");
        }
        return roles;
    }

    /**
     * Builds the per-request catalog of guarded tools: those, and only those, the caller may use.
     *
     * @param guardedTools the guarded tools and their executors
     * @param rolesByTool  required roles per tool name
     * @param roleSource   supplies the caller's roles, consulted on <b>every</b> request rather than
     *                     captured once — an assistant is often application-scoped and built at
     *                     startup, when there is no caller to capture
     * @return a provider LangChain4j consults before each model call
     */
    public static ToolProvider provider(Map<ToolSpecification, ToolExecutor> guardedTools,
                                        Map<String, Set<String>> rolesByTool,
                                        Supplier<EasyGuardRoles> roleSource) {
        return request -> {
            EasyGuardRoles caller = roleSource.get();
            Map<ToolSpecification, ToolExecutor> visible = new HashMap<>();
            guardedTools.forEach((spec, executor) -> {
                if (holdsAnyRole(caller, rolesByTool.get(spec.name()))) {
                    visible.put(spec, executor);
                }
            });
            return new ToolProviderResult(visible);
        };
    }

    /**
     * Reports whether the caller holds any one of the roles a tool requires.
     *
     * @param caller   the resolved role source
     * @param required the roles the tool accepts; {@code null} or empty means it is not guarded
     * @return {@code true} if the tool may be offered to this caller
     */
    static boolean holdsAnyRole(EasyGuardRoles caller, Set<String> required) {
        if (required == null || required.isEmpty()) {
            return true;
        }
        for (String role : required) {
            if (caller.callerHasRole(role)) {
                return true;
            }
        }
        return false;
    }
}
