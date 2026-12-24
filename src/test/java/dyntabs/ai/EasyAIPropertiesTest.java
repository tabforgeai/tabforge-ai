package dyntabs.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Properties;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Where a setting comes from when more than one source offers one.
 *
 * <p>The rule under test exists because this project lost its own demo API key twice: the only place
 * for a key was a file inside the build, so keeping it out of version control meant remembering to
 * empty that file, and an emptied file is a lost key. An environment variable never enters the
 * artifact.</p>
 *
 * <p>The real process environment cannot be mutated from a test, so the overlay is exercised through
 * the package-private {@code load(UnaryOperator)} seam that exists for exactly this reason.</p>
 */
@DisplayName("Settings: file, environment, and which wins")
class EasyAIPropertiesTest {

    private static UnaryOperator<String> env(Map<String, String> values) {
        return values::get;
    }

    @Test
    @DisplayName("a key name becomes a variable name by one mechanical rule")
    void keyNamesMapToVariableNames() {
        assertThat(EasyAIProperties.environmentNameOf("easyai.api-key")).isEqualTo("EASYAI_API_KEY");
        assertThat(EasyAIProperties.environmentNameOf("easyai.stt.api-key"))
                .isEqualTo("EASYAI_STT_API_KEY");
        assertThat(EasyAIProperties.environmentNameOf("easyai.decision.api-key"))
                .isEqualTo("EASYAI_DECISION_API_KEY");
        assertThat(EasyAIProperties.environmentNameOf("easyai.base-url")).isEqualTo("EASYAI_BASE_URL");
    }

    @Test
    @DisplayName("with no properties file at all, the environment alone can configure the library")
    void environmentAloneIsEnough() {
        Properties props = EasyAIProperties.load(env(Map.of(
                "EASYAI_API_KEY", "gsk-from-the-environment",
                "EASYAI_MODEL_NAME", "openai/gpt-oss-120b")));

        assertThat(props.getProperty("easyai.api-key")).isEqualTo("gsk-from-the-environment");
        assertThat(props.getProperty("easyai.model-name")).isEqualTo("openai/gpt-oss-120b");
    }

    @Test
    @DisplayName("a variable is trimmed, because an exported value often carries whitespace")
    void valuesAreTrimmed() {
        Properties props = EasyAIProperties.load(env(Map.of("EASYAI_API_KEY", "  gsk-padded  ")));

        assertThat(props.getProperty("easyai.api-key")).isEqualTo("gsk-padded");
    }

    @Test
    @DisplayName("a blank variable is no answer at all, so it does not overwrite anything")
    void blankVariableIsIgnored() {
        Properties props = EasyAIProperties.load(env(Map.of("EASYAI_API_KEY", "   ")));

        assertThat(props.getProperty("easyai.api-key")).isNull();
    }

    @Test
    @DisplayName("nothing anywhere means nothing is invented")
    void noSourceMeansNoValue() {
        Properties props = EasyAIProperties.load(env(Map.of()));

        assertThat(props.getProperty("easyai.api-key")).isNull();
        assertThat(props.getProperty("easyai.base-url")).isNull();
    }

    @Test
    @DisplayName("a settings file that exists is not consulted for a key it does not carry")
    void unknownKeysAreNotFabricated() {
        Properties props = EasyAIProperties.load(env(Map.of("EASYAI_SOMETHING_ELSE", "x")));

        assertThat(props.getProperty("easyai.something-else")).isNull();
    }

    @Test
    @DisplayName("a value in the file wins over the environment, because code and config are deliberate")
    void fileBeatsEnvironment() {
        Properties fromFile = new Properties();
        fromFile.setProperty("easyai.api-key", "gsk-from-the-file");

        EasyAIProperties.overlayEnvironment(fromFile, env(Map.of("EASYAI_API_KEY", "gsk-from-the-env")));

        assertThat(fromFile.getProperty("easyai.api-key")).isEqualTo("gsk-from-the-file");
    }

    @Test
    @DisplayName("a BLANK value in the file lets the environment through — the stripped-for-commit case")
    void blankFileValueYieldsToTheEnvironment() {
        Properties stripped = new Properties();
        stripped.setProperty("easyai.api-key", "");          // exactly what a committed file looks like
        stripped.setProperty("easyai.base-url", "https://api.groq.com/openai/v1");

        EasyAIProperties.overlayEnvironment(stripped, env(Map.of("EASYAI_API_KEY", "gsk-from-the-env")));

        assertThat(stripped.getProperty("easyai.api-key")).isEqualTo("gsk-from-the-env");
        assertThat(stripped.getProperty("easyai.base-url"))
                .as("a non-secret the file does carry must be left exactly as it is")
                .isEqualTo("https://api.groq.com/openai/v1");
    }

    @Test
    @DisplayName("a key only the file mentions is still fillable from the environment")
    void fileMentionedKeysAreCovered() {
        Properties fromFile = new Properties();
        fromFile.setProperty("easyai.stt.api-key", "   ");   // present, blank

        EasyAIProperties.overlayEnvironment(fromFile, env(Map.of("EASYAI_STT_API_KEY", "gsk-stt")));

        assertThat(fromFile.getProperty("easyai.stt.api-key")).isEqualTo("gsk-stt");
    }
}
