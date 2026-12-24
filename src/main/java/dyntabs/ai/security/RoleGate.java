package dyntabs.ai.security;

import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import dev.langchain4j.service.tool.policy.ToolCallPolicy;
import dev.langchain4j.service.tool.policy.ToolCallPolicyDecision;
import dev.langchain4j.service.tool.policy.ToolCallPolicyRequest;
import dev.langchain4j.service.tool.policy.ToolCallPolicyResult;

import dyntabs.ai.event.EventEmitter;

/**
 * The second half of {@code @EasyGuard}: a last check, after the model has chosen a tool and before
 * the method runs.
 *
 * <p>The analogy: the catalog filter is the locked cabinet, so the tool is never on the wall for
 * someone without the key. This is the guard at the door who still asks — because a model can name a
 * tool it was never shown, and because a catalog built in one security context could in principle be
 * reused in another.</p>
 *
 * <h2>Deny only, never suspend — and why that is not a limitation</h2>
 *
 * <p>LangChain4j can also return "require approval" here, parking the invocation until a human
 * resumes it. This gate deliberately never does, and {@link #canRequireApproval()} says so. The
 * reason was measured, not assumed: a policy that <em>might</em> suspend makes LangChain4j demand a
 * {@code ChatMemory} and forces <b>every method of the application's assistant interface</b> to
 * return {@code Result<T>}, {@code CompletableFuture<Result<T>>} or {@code TokenStream}:</p>
 *
 * <pre>
 * IllegalConfigurationException: The AI Service method 'ask' returns java.lang.String, which cannot
 * return a suspended invocation ... every method must return Result&lt;T&gt;, ...
 * </pre>
 *
 * <p>Asking for role gating must not rewrite the signatures of code that has nothing to do with
 * roles. So gating costs the application nothing: no imposed memory, no changed return types.
 * Human-in-the-loop approval is a separate, explicitly opt-in feature that states that price up
 * front.</p>
 *
 * <h2>What a denial looks like to the model</h2>
 *
 * <p>{@code deny(String)} hands its text back as the tool result, so the assistant can answer
 * something truthful — "issuing a credit note requires a finance manager" — rather than paraphrasing
 * an {@code EJBAccessException} and thereby confirming that the capability exists.</p>
 *
 * @see dyntabs.ai.annotation.EasyGuard
 * @see EasyGuardRoles
 * @since 4.1.0
 */
public final class RoleGate implements ToolCallPolicy {

    /**
     * Does the per-call decision. Built from {@link ToolCallPolicy#forEachToolCall} so the result
     * objects are assembled by LangChain4j rather than by hand here.
     */
    private final ToolCallPolicy delegate;

    /**
     * Creates a gate over the guarded tools.
     *
     * @param rolesByTool required roles per tool name; a tool absent from this map is not guarded
     * @param roleSource  supplies the caller's roles, consulted <b>per call</b> rather than captured
     *                    once — a reference resolved at build time could belong to whichever request
     *                    happened to be building the assistant, which for an application-scoped
     *                    assistant is no request at all
     * @param emitter    the event stream the guard decision is recorded on; emitting is a no-op when
     *                    the application registered no listener
     */
    public RoleGate(Map<String, Set<String>> rolesByTool, Supplier<EasyGuardRoles> roleSource,
            EventEmitter emitter) {
        this.delegate = ToolCallPolicy.forEachToolCall((call, request) -> {
            Set<String> required = rolesByTool.get(call.toolName());

            // Not guarded: nothing to say about it. This also covers a name the model invented that
            // matches no tool at all — inventing policy for unknown tools is not this gate's job.
            if (required == null || required.isEmpty()) {
                return ToolCallPolicyDecision.allow();
            }

            EasyGuardRoles caller = roleSource.get();
            for (String role : required) {
                if (caller.callerHasRole(role)) {
                    emitter.guard(call.toolName(), caller.callerName(), required, true);
                    return ToolCallPolicyDecision.allow();
                }
            }

            emitter.guard(call.toolName(), caller.callerName(), required, false);
            return ToolCallPolicyDecision.deny("Not permitted: '" + call.toolName()
                    + "' requires one of these roles: " + required + ".");
        });
    }

    @Override
    public ToolCallPolicyResult decide(ToolCallPolicyRequest request) {
        return delegate.decide(request);
    }

    /**
     * Declares that this policy never parks an invocation for human approval.
     *
     * <p>The one method that keeps role gating free. See the class documentation for the measured
     * consequence of leaving it at its default.</p>
     *
     * @return always {@code false}
     */
    @Override
    public boolean canRequireApproval() {
        return false;
    }
}
