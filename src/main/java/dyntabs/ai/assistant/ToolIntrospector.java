package dyntabs.ai.assistant;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;

import dev.langchain4j.agent.tool.ToolSpecification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dyntabs.ai.annotation.EasyTool;

/**
 * Uses reflection to discover tool methods on POJOs (and EJB proxies) and build
 * {@link ToolSpecification} instances for them.
 *
 * <p><b>Exposure policy (since 3.0.0):</b> two entry points with different safety postures.</p>
 * <ul>
 *   <li>{@link #introspect(Object...)} — <b>opt-in (default, safe):</b> only methods annotated
 *       with {@link EasyTool} are turned into tools. Unannotated methods stay invisible to the
 *       model. This is what {@code withTools(...)} uses.</li>
 *   <li>{@link #introspectAllPublic(Object...)} — <b>escape hatch (unsafe):</b> every eligible
 *       public method becomes a tool, annotated or not. This is what
 *       {@code withAllPublicMethodsAsTools(...)} uses and should be reserved for prototypes.</li>
 * </ul>
 */
public final class ToolIntrospector {

    /** Logs the one thing this class can usefully complain about: a tool source that gave nothing. */
    private static final Logger LOG = LoggerFactory.getLogger(ToolIntrospector.class);

    private ToolIntrospector() {
    }

    /** Jakarta EJB annotation class names to detect on the superclass. */
    /**
     * Annotations that mark a class the container will hand out behind a generated subclass.
     *
     * <p>EJB and normal-scoped CDI beans are both proxied, and a proxy is what breaks parameter
     * names: the generated override is compiled at runtime without the {@code MethodParameters}
     * attribute, so reflection on it reports {@code arg0}, {@code arg1}. The real class, compiled
     * with {@code -parameters}, has the names - so the fix is to look there instead.</p>
     *
     * <p>{@code @Dependent} is listed although it is not proxied: it costs nothing and spares the
     * next reader from wondering whether its absence was deliberate.</p>
     */
    private static final String[] PROXIED_BEAN_ANNOTATIONS = {
        "jakarta.ejb.Stateless",
        "jakarta.ejb.Stateful",
        "jakarta.ejb.Singleton",
        "jakarta.enterprise.context.ApplicationScoped",
        "jakarta.enterprise.context.SessionScoped",
        "jakarta.enterprise.context.RequestScoped",
        "jakarta.enterprise.context.ConversationScoped",
        "jakarta.enterprise.context.Dependent",
        "jakarta.inject.Singleton"
    };

    /**
     * Discovers <b>opt-in</b> tool methods — those annotated with {@link EasyTool} — on the
     * given objects and creates a {@link ToolMethod} entry for each. Unannotated methods are
     * ignored, so they can never be invoked by the model.
     *
     * <p>If the object is a Jakarta EJB proxy (CDI/Weld-injected {@code @Stateless},
     * {@code @Stateful}, or {@code @Singleton} bean), the methods are read from
     * the actual bean class (the proxy's superclass) while the proxy instance is
     * kept as the invocation target. This ensures method calls still go through
     * the container pipeline (transactions, security, interceptors).</p>
     *
     * @param toolObjects the service objects to scan (POJOs or injected EJB proxies)
     * @return one {@link ToolMethod} per {@code @EasyTool}-annotated method
     */
    public static List<ToolMethod> introspect(Object... toolObjects) {
        return discover(false, toolObjects);
    }

    /**
     * Discovers <b>every eligible public method</b> (annotated or not) on the given objects.
     *
     * <p><b>Unsafe by design.</b> This is the escape hatch behind
     * {@code withAllPublicMethodsAsTools(...)} and exposes the whole public surface of the
     * beans to the model. Prefer {@link #introspect(Object...)} plus {@link EasyTool}
     * everywhere but throwaway prototypes.</p>
     *
     * @param toolObjects the service objects to scan (POJOs or injected EJB proxies)
     * @return one {@link ToolMethod} per eligible public method
     */
    public static List<ToolMethod> introspectAllPublic(Object... toolObjects) {
        return discover(true, toolObjects);
    }

    private static List<ToolMethod> discover(boolean exposeAll, Object... toolObjects) {
        List<ToolMethod> result = new ArrayList<>();

        for (Object obj : toolObjects) {
            Class<?> targetClass = resolveTargetClass(obj);
            int foundOnThisObject = 0;

            for (Method method : targetClass.getDeclaredMethods()) {
                if (isEligible(method, exposeAll)) {
                    ToolSpecification spec = buildSpecification(method);
                    // Use the proxy (obj) as invocation target, not the invocation class
                    result.add(new ToolMethod(spec, obj, method));
                    foundOnThisObject++;
                }
            }

            if (foundOnThisObject == 0) {
                warnAboutAToolObjectWithNoTools(targetClass, exposeAll);
            }
        }

        return result;
    }

    /**
     * Warns that an object offered as a tool source contributed nothing.
     *
     * <p>This exists because of a real, shipped bug: the starter project passed a service with three
     * useful methods to {@code withServices(...)}, none of them annotated, and got an agent with an
     * empty tool catalog. Nothing failed, nothing was logged, and the agent politely explained it
     * could not help — for months. Only a measurement found it.</p>
     *
     * <p>It is a warning and not an exception on purpose: passing an object that yields no tools can
     * be legitimate, and breaking a build over a style choice would be worse than the silence. But
     * silence is the wrong default, because the mistake it hides looks exactly like a working
     * application.</p>
     *
     * @param targetClass the class that contributed no tools, already unwrapped from any proxy
     * @param exposeAll   whether the escape hatch was in use, which changes the advice
     */
    private static void warnAboutAToolObjectWithNoTools(Class<?> targetClass, boolean exposeAll) {
        if (exposeAll) {
            LOG.warn("{} was passed as a tool source but has no public methods, so the model gets"
                    + " no tools from it.", targetClass.getName());
        } else {
            LOG.warn("{} was passed as a tool source but has no @EasyTool methods, so the model gets"
                    + " no tools from it. Annotate the methods you want callable with @EasyTool, or"
                    + " use withAllPublicMethodsAsTools()/withAllPublicMethodsAsServices() for a"
                    + " prototype.", targetClass.getName());
        }
    }

    /**
     * Resolves the actual bean class behind a container proxy.
     *
     * <p>Jakarta containers hand out generated subclasses for both EJBs and normal-scoped CDI beans.
     * The proxy declares overrides that delegate to the real instance, and those overrides are
     * generated at runtime — <b>without</b> the {@code MethodParameters} attribute that
     * {@code -parameters} writes. Read a proxy and every argument is called {@code arg0},
     * {@code arg1}; read the bean class and they keep the names the developer chose.</p>
     *
     * <p><b>Why that matters more than it looks.</b> A tool's parameter names are part of what the
     * model reads when it decides how to call it. {@code checkStock(arg0, arg1)} forces it to infer
     * from the description what {@code checkStock(prodName, quantity)} states outright. This was
     * found in a live demo: {@code @Stateless} services described themselves properly while
     * {@code @ApplicationScoped} ones did not, because only the EJB proxy was being unwrapped.</p>
     *
     * <p>The test is the superclass: if it carries a bean-defining annotation from
     * {@link #PROXIED_BEAN_ANNOTATIONS}, the object is treated as a proxy and the superclass is used
     * for discovery. A plain subclass of a plain class is left alone.</p>
     *
     * @param obj the tool object (possibly a proxy)
     * @return the class to use for method discovery
     */
    public static Class<?> resolveTargetClass(Object obj) {
        Class<?> clazz = obj.getClass();
        Class<?> superclass = clazz.getSuperclass();

        if (superclass != null && superclass != Object.class) {
            if (isProxiedBeanClass(superclass)) {
                return superclass;
            }
        }

        return clazz;
    }

    private static boolean isProxiedBeanClass(Class<?> clazz) {
        for (Annotation annotation : clazz.getAnnotations()) {
            String annotationName = annotation.annotationType().getName();
            for (String beanAnnotation : PROXIED_BEAN_ANNOTATIONS) {
                if (annotationName.equals(beanAnnotation)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isEligible(Method method, boolean exposeAll) {
        if (!Modifier.isPublic(method.getModifiers())) return false;
        if (Modifier.isStatic(method.getModifiers())) return false;
        if (method.isSynthetic()) return false;
        if (method.isBridge()) return false;
        // Exclude Object methods
        try {
            Object.class.getMethod(method.getName(), method.getParameterTypes());
            return false;
        } catch (NoSuchMethodException e) {
            // Opt-in gate: unless the caller explicitly asked to expose everything,
            // a method is only a tool if it carries @EasyTool. This is the safe default
            // that keeps state-mutating methods off the model's reach until deliberately opted in.
            if (!exposeAll && method.getAnnotation(EasyTool.class) == null) return false;
            return true;
        }
    }

    static ToolSpecification buildSpecification(Method method) {
        ToolSpecification.Builder builder = ToolSpecification.builder()
                .name(method.getName());

        // Use the @EasyTool description when it carries a non-blank one; otherwise (bare
        // @EasyTool, or a method exposed via the escape hatch) fall back to the method name.
        EasyTool easyTool = method.getAnnotation(EasyTool.class);
        if (easyTool != null && !easyTool.value().isBlank()) {
            builder.description(easyTool.value());
        } else {
            builder.description(method.getName());
        }

        // Build parameters schema
        Parameter[] params = method.getParameters();
        if (params.length > 0) {
            JsonObjectSchema.Builder schemaBuilder = JsonObjectSchema.builder();
            List<String> requiredParams = new ArrayList<>();

            for (Parameter param : params) {
                String paramName = param.getName();
                Class<?> paramType = param.getType();
                addParameter(schemaBuilder, paramName, paramType);
                requiredParams.add(paramName);
            }

            schemaBuilder.required(requiredParams);
            builder.parameters(schemaBuilder.build());
        }

        return builder.build();
    }

    private static void addParameter(JsonObjectSchema.Builder schema, String name, Class<?> type) {
        if (type == String.class) {
            schema.addStringProperty(name);
        } else if (type == int.class || type == Integer.class
                || type == long.class || type == Long.class) {
            schema.addIntegerProperty(name);
        } else if (type == double.class || type == Double.class
                || type == float.class || type == Float.class) {
            schema.addNumberProperty(name);
        } else if (type == boolean.class || type == Boolean.class) {
            schema.addBooleanProperty(name);
        } else {
            // Fallback: treat as string
            schema.addStringProperty(name);
        }
    }
}
