package dyntabs.ai.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;

import dyntabs.ai.annotation.EasyTool;

/**
 * A tool source that contributes nothing must say so.
 *
 * <p>Written after a shipped bug: the starter project handed a service with three useful methods to
 * {@code withServices(...)}, none of them annotated, and the agent ran for months with an empty tool
 * catalog. Nothing failed and nothing was logged — the application looked like it worked. These
 * tests pin the warning that would have caught it in the first log line.</p>
 */
@DisplayName("A tool source that yields no tools warns")
class ToolSourceWarningTest {

    /** The mistake itself: useful methods, no annotations. */
    public static class ForgotTheAnnotations {
        public String getCurrentDateTime() {
            return "now";
        }

        public String add(double a, double b) {
            return String.valueOf(a + b);
        }
    }

    /** A correctly annotated service, which must stay silent. */
    public static class Annotated {
        @EasyTool("Returns the current time.")
        public String getCurrentDateTime() {
            return "now";
        }
    }

    /** Genuinely empty, for the escape-hatch wording. */
    public static class Empty {
    }

    /** Collects log events so the warning can be asserted rather than eyeballed. */
    private static final class Capture extends AppenderBase<ILoggingEvent> {
        private final List<ILoggingEvent> events = new ArrayList<>();

        @Override
        protected void append(ILoggingEvent event) {
            events.add(event);
        }
    }

    private Capture capture;
    private Logger logger;

    @BeforeEach
    void attachAppender() {
        capture = new Capture();
        capture.start();
        logger = (Logger) LoggerFactory.getLogger(ToolIntrospector.class);
        logger.addAppender(capture);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(capture);
    }

    private List<String> warnings() {
        return capture.events.stream()
                .filter(e -> e.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    @Test
    @DisplayName("a service with no @EasyTool warns, naming the class and the fix")
    void unannotatedServiceWarns() {
        List<ToolMethod> tools = ToolIntrospector.introspect(new ForgotTheAnnotations());

        assertThat(tools).isEmpty();
        assertThat(warnings()).hasSize(1);
        assertThat(warnings().get(0))
                .contains("ForgotTheAnnotations")
                .contains("@EasyTool")
                .contains("withAllPublicMethodsAsTools");
    }

    @Test
    @DisplayName("a properly annotated service says nothing")
    void annotatedServiceIsSilent() {
        assertThat(ToolIntrospector.introspect(new Annotated())).hasSize(1);
        assertThat(warnings()).isEmpty();
    }

    @Test
    @DisplayName("each silent object is named, not just the first")
    void everyEmptySourceIsNamed() {
        ToolIntrospector.introspect(new ForgotTheAnnotations(), new Annotated(), new Empty());

        assertThat(warnings()).hasSize(2);
        assertThat(String.join(" | ", warnings()))
                .contains("ForgotTheAnnotations")
                .contains("Empty");
    }

    @Test
    @DisplayName("under the escape hatch the advice changes, because @EasyTool is not the problem")
    void escapeHatchWordingDiffers() {
        ToolIntrospector.introspectAllPublic(new Empty());

        assertThat(warnings()).hasSize(1);
        assertThat(warnings().get(0))
                .contains("no public methods")
                .doesNotContain("@EasyTool");
    }
}
