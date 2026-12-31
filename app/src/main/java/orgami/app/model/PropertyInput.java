package orgami.app.model;

import java.time.LocalDate;
import java.util.Optional;
import orgami.app.i18n.Messages;
import orgami.app.model.InspectorModel.Property;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.properties.TypedValue;

/**
 * Reads what the user types for a property, by its type. A date is typed as in the popover of dates
 * ({@link DateInput}), without a time. Immutable; it reads no clock.
 */
public final class PropertyInput {
  private final Messages messages;
  private final LocalDate today;

  public PropertyInput(Messages messages, LocalDate today) {
    this.messages = messages;
    this.today = today;
  }

  /**
   * Returns the text that the file would get; nothing if what is typed does not match the type. The
   * text that the property has stays as it is if the new one means the same.
   */
  public Optional<String> read(Property property, String typed) {
    String text = typed.strip();
    return property
        .definition()
        .parse(text)
        .or(() -> date(property, text))
        .map(value -> {
          String written = property.definition().formatOver(property.value(), value);
          // In hours it would say what the preferences make of it, and no more what was typed.
          return !written.equals(property.value()) && property.definition().dependsOnUnits(text)
              ? text
              : written;
        });
  }

  /** Returns why a text cannot be the value of a property, in words. */
  public Optional<String> problem(Property property, String typed) {
    return read(property, typed).isPresent()
        ? Optional.empty()
        : Optional.of(messages.text("property.invalid." + type(property)));
  }

  /** Returns what an empty field shows of the form of its value; possibly empty. */
  public String example(Property property) {
    return messages.text("property.example." + type(property));
  }

  /** Returns what is said of a value of the file that does not match its type, if it does not. */
  public Optional<String> notice(Property property) {
    return property.valid()
        ? Optional.empty()
        : Optional.of(PropertyWords.mismatch(messages, type(property)));
  }

  private static String type(Property property) {
    return property.definition().type().word();
  }

  private Optional<TypedValue> date(Property property, String text) {
    if (property.definition().type() != TypedProperty.Type.DATE) {
      return Optional.empty();
    }
    LocalDate shown =
        property
            .definition()
            .parse(property.value())
            .map(value -> ((TypedValue.Date) value).date())
            .orElse(today);
    return new DateInput(messages, today, shown).read(text)
                instanceof DateInput.Typed(Optional<LocalDate> day, var times)
            && times.isEmpty()
        ? day.map(TypedValue.Date::new)
        : Optional.empty();
  }
}
