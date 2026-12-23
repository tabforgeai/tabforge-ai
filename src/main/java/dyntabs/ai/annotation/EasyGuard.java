package dyntabs.ai.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Restricts an {@link EasyTool} to callers who hold at least one of the named roles.
 *
 * <p>The analogy: {@code @EasyTool} puts a tool on the workshop wall where the assistant can reach
 * it. {@code @EasyGuard} puts that one tool in a cabinet whose key only some people carry — and,
 * crucially, the cabinet is opaque. Someone without the key does not see a locked door and wonder
 * what is behind it; for them the tool is simply not on the wall.</p>
 *
 * <h2>What it does, in two places</h2>
 *
 * <p>The annotation is read twice per request, and that is the whole point:</p>
 *
 * <ol>
 *   <li><b>Before the model is asked anything</b>, a guarded tool is left out of the catalog for a
 *       caller without the role. The model cannot choose it, cannot name it, and cannot leak its
 *       existence in an apology.</li>
 *   <li><b>Before the method runs</b>, the role is checked again and the call is denied if it does
 *       not hold. This is not duplicated paranoia: a model can invent a tool name it was never
 *       shown, and a catalog built in one security context could be reused in another.</li>
 * </ol>
 *
 * <h2>Why not rely on {@code @RolesAllowed}</h2>
 *
 * <p>An EJB's own {@code @RolesAllowed} does stop the call — but only <em>after</em> the model has
 * already chosen it. The assistant then receives an {@code EJBAccessException} and paraphrases it
 * to the user, which both ends the conversation in a dead end and tells the user that a capability
 * exists and what it is called. {@code @EasyGuard} answers earlier, and can answer honestly:
 * "issuing a credit note requires a finance manager".</p>
 *
 * <p>Container security is still worth keeping. This annotation governs what the <em>assistant</em>
 * can reach; {@code @RolesAllowed} governs what any caller can reach, including code paths that
 * have nothing to do with AI.</p>
 *
 * <h2>Example</h2>
 *
 * <pre>{@code
 * @EasyTool("Returns the order with the given id.")
 * public DemoOrder getOrder(String orderId) { ... }            // every caller
 *
 * @EasyTool("Issues a credit note that reverses an invoice.")
 * @EasyGuard(roles = "FINANCE_MANAGER")
 * public String issueCreditNote(String orderId, String reason) { ... }
 * }</pre>
 *
 * <p>A caller in the role {@code AGENT} is offered {@code getOrder} and nothing else. A caller in
 * {@code FINANCE_MANAGER} is offered both.</p>
 *
 * <h2>Where the roles come from</h2>
 *
 * <p>From {@link dyntabs.ai.security.EasyGuardRoles}, which defaults to the Jakarta Security caller
 * and <b>fails closed</b>: when no role source can be resolved at all, every guarded tool is hidden
 * and denied rather than quietly allowed.</p>
 *
 * <p>Listing several roles means <b>any one of them</b> is enough:</p>
 *
 * <pre>{@code
 * @EasyGuard(roles = { "FINANCE_MANAGER", "AUDITOR" })   // either role may call it
 * }</pre>
 *
 * <p>An empty {@code roles} array is rejected at build time rather than silently treated as
 * "everyone" — a guard that guards nothing is far more likely to be a mistake than an intention.</p>
 *
 * @see EasyTool
 * @see dyntabs.ai.security.EasyGuardRoles
 * @since 4.1.0
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface EasyGuard {

    /**
     * The roles that may reach this tool; holding any one of them is enough.
     *
     * @return one or more role names, as the container knows them
     */
    String[] roles();
}
