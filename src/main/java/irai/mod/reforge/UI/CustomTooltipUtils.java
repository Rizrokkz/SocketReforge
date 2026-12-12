package irai.mod.reforge.UI;

import java.lang.reflect.Method;
import java.util.List;

import org.bson.BsonArray;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonString;

import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;

/** Shared builder for the styled, rich-text Custom UI tooltips. */
public final class CustomTooltipUtils {
    private static final String TOOLTIP_TEXT_SUFFIX = ".TooltipText";
    private static final Method SET_BSON_VALUE = resolveSetBsonValue();

    private CustomTooltipUtils() {}

    public record Span(String text, String color, boolean bold) {}

    /** Sets a plain tooltip body using the same styled tooltip renderer as the skill tree. */
    public static void setText(UICommandBuilder commands, String tooltipTextSelector, String text) {
        if (text == null || text.isBlank()) {
            setSpans(commands, tooltipTextSelector, List.of());
            return;
        }
        setSpans(commands, tooltipTextSelector, List.of(new Span(text, null, false)));
    }

    /** Sets individually colored and weighted runs for a TooltipText property. */
    public static void setSpans(UICommandBuilder commands, String tooltipTextSelector,
                                List<Span> spans) {
        if (commands == null || tooltipTextSelector == null || SET_BSON_VALUE == null) return;
        String spansSelector = toSpansSelector(tooltipTextSelector);
        if (spansSelector == null) return;

        try {
            BsonArray values = new BsonArray();
            if (spans != null) {
                for (Span span : spans) {
                    if (span == null || span.text() == null || span.text().isEmpty()) continue;
                    BsonDocument value = new BsonDocument("Text", new BsonString(span.text()));
                    if (span.color() != null && !span.color().isBlank()) {
                        value.append("Color", new BsonString(span.color()));
                    }
                    if (span.bold()) value.append("IsBold", BsonBoolean.TRUE);
                    values.add(value);
                }
            }
            SET_BSON_VALUE.invoke(commands, spansSelector, values);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Keep tooltip span support optional for compatibility with older server builds.
        }
    }

    private static String toSpansSelector(String tooltipTextSelector) {
        if (tooltipTextSelector.endsWith(TOOLTIP_TEXT_SUFFIX)) {
            return tooltipTextSelector.substring(0,
                    tooltipTextSelector.length() - "TooltipText".length()) + "TooltipTextSpans";
        }
        return null;
    }

    private static Method resolveSetBsonValue() {
        try {
            Method method = UICommandBuilder.class.getDeclaredMethod(
                    "setBsonValue", String.class, org.bson.BsonValue.class);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }
}
