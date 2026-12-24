package dyntabs.ai;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import java.util.function.UnaryOperator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The single place {@code easyai.properties} is read, and the single place environment variables are
 * allowed to override it.
 *
 * <p><b>The analogy:</b> the properties file is the recipe card that ships in the box, and the
 * environment is the note the cook sticks on the fridge of <em>this</em> kitchen. The note wins,
 * because the box is the same in every kitchen and the note is not.</p>
 *
 * <h2>Why an environment variable at all</h2>
 *
 * <p>Until 4.1.0 the only place for an API key was {@code easyai.properties} — a file that lives
 * inside the built artifact. Keeping a secret out of version control then depended on remembering to
 * empty that file before every commit, and this project lost its own demo key to exactly that,
 * twice. A key supplied by the environment never enters the artifact, so the file can ship empty
 * forever.</p>
 *
 * <h2>The rule, in order</h2>
 *
 * <ol>
 *   <li>a per-call override such as {@code withApiKey(...)} — the most specific, always wins;</li>
 *   <li>{@code EasyAI.configure(...)} — set once in application code;</li>
 *   <li>an environment variable, e.g. {@code EASYAI_API_KEY};</li>
 *   <li>{@code easyai.properties} on the classpath.</li>
 * </ol>
 *
 * <p>The environment sits <em>above</em> the file on purpose: the file is baked into the WAR and is
 * identical in development and production, while the environment is what distinguishes them. It sits
 * <em>below</em> anything written in Java, because code that names a key explicitly is a deliberate
 * instruction and must never be silently overruled by a variable someone exported months ago.</p>
 *
 * <h2>How a key becomes a variable name</h2>
 *
 * <p>Uppercase it and turn every dot and dash into an underscore. No list is maintained anywhere, so
 * a setting added later is covered automatically:</p>
 *
 * <pre>
 *   easyai.api-key           -&gt;  EASYAI_API_KEY
 *   easyai.stt.api-key       -&gt;  EASYAI_STT_API_KEY
 *   easyai.decision.api-key  -&gt;  EASYAI_DECISION_API_KEY
 *   easyai.base-url          -&gt;  EASYAI_BASE_URL
 *   easyai.model-name        -&gt;  EASYAI_MODEL_NAME
 * </pre>
 *
 * <p>A variable is consulted only where the file has nothing to say. A <b>blank</b> value in the file
 * counts as nothing to say — which matters, because {@code easyai.api-key=} with an empty value is
 * precisely what a stripped-for-commit file looks like.</p>
 *
 * @since 4.1.0
 */
public final class EasyAIProperties {

    private static final Logger log = LoggerFactory.getLogger(EasyAIProperties.class);

    /** The classpath resource every capability reads its settings from. */
    private static final String PROPERTIES_FILE = "easyai.properties";

    /** Only settings under this prefix are read from the environment. */
    private static final String PREFIX = "easyai.";

    private EasyAIProperties() {
        // Utility class.
    }

    /**
     * Loads {@code easyai.properties} and lets {@code EASYAI_*} environment variables fill the gaps.
     *
     * @return the effective settings; empty when neither source provides anything
     */
    public static Properties load() {
        return load(System::getenv);
    }

    /**
     * Same as {@link #load()}, with the environment supplied by the caller.
     *
     * <p>Package-private so a test can exercise the overlay without the impossible step of mutating
     * the real process environment.</p>
     *
     * @param environment resolves a variable name to its value, or {@code null}
     * @return the effective settings
     */
    static Properties load(UnaryOperator<String> environment) {
        Properties props = new Properties();

        try (InputStream is = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream(PROPERTIES_FILE)) {
            if (is != null) {
                props.load(is);
                log.debug("Loaded EasyAI configuration from {}", PROPERTIES_FILE);
            } else {
                log.debug("{} not found on classpath, using defaults and the environment",
                        PROPERTIES_FILE);
            }
        } catch (IOException e) {
            log.warn("Failed to load {}: {}", PROPERTIES_FILE, e.getMessage());
        }

        overlayEnvironment(props, environment);
        return props;
    }

    /**
     * Converts a settings key to its environment variable name.
     *
     * @param key a dotted settings key, e.g. {@code easyai.stt.api-key}
     * @return the variable name, e.g. {@code EASYAI_STT_API_KEY}
     */
    public static String environmentNameOf(String key) {
        return key.toUpperCase(java.util.Locale.ROOT).replace('.', '_').replace('-', '_');
    }

    /**
     * Fills in, from the environment, every known setting the file left blank.
     *
     * <p>Package-private rather than private so a test can prove the precedence rule against a
     * pre-populated file, which is the one thing this class exists to get right.</p>
     *
     * <p>Package-private rather than private so a test can prove the precedence rule against a
     * pre-populated file, which is the one thing this class exists to get right.</p>
     *
     * <p>Only keys the file itself mentions can be filled this way — plus the settings in
     * {@link #ALWAYS_CHECKED}, so that a project shipping no properties file at all can still be
     * configured entirely from the environment.</p>
     */
    static void overlayEnvironment(Properties props, UnaryOperator<String> environment) {
        java.util.Set<String> keys = new java.util.LinkedHashSet<>(ALWAYS_CHECKED);
        props.stringPropertyNames().stream().filter(k -> k.startsWith(PREFIX)).forEach(keys::add);

        for (String key : keys) {
            if (!isBlank(props.getProperty(key))) {
                continue;                       // the file has an answer; leave it alone
            }
            String value = environment.apply(environmentNameOf(key));
            if (!isBlank(value)) {
                props.setProperty(key, value.trim());
                log.debug("{} taken from the environment variable {}", key, environmentNameOf(key));
            }
        }
    }

    /**
     * Settings looked up in the environment even when no properties file exists.
     *
     * <p>Deliberately short: these are the ones without which nothing works at all. Anything else is
     * discovered from the file, so the list never has to grow in step with the feature set.</p>
     */
    private static final java.util.List<String> ALWAYS_CHECKED = java.util.List.of(
            "easyai.api-key",
            "easyai.provider",
            "easyai.model-name",
            "easyai.base-url");

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
