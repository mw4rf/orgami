package orgami.app.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import orgami.app.i18n.Messages;
import orgami.app.model.InspectorModel.PriorityChoice;
import orgami.app.model.InspectorModel.Property;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.ListItem.TagMark;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.settings.Settings;
import orgami.engine.settings.TagSettings;

/**
 * What the inspector shows of several entries: what they have in common, and where they differ.
 * Immutable; made in the background from the state of the session.
 *
 * @param locked how many of them are in a file that cannot be changed
 * @param states the keywords that at least one of the files accepts
 * @param priorities those that at least one of the files accepts, the highest first
 * @param tags those that at least one entry has itself
 * @param offeredTags what to choose from, each once, with the key of the first file that has one
 * @param properties those that at least one entry has itself, without the identifier
 * @param addable properties that the preferences declare and no entry has
 */
public record SeveralModel(
    List<SelectedEntry> entries,
    int locked,
    Shared<Optional<KeywordMark>> state,
    List<Offered<KeywordMark>> states,
    Shared<Optional<PriorityChoice>> priority,
    List<Offered<PriorityChoice>> priorities,
    List<Offered<TagMark>> tags,
    List<TagSettings.Offered> offeredTags,
    Shared<Optional<DateMark>> scheduled,
    Shared<Optional<DateMark>> deadline,
    List<SharedProperty> properties,
    List<Property> addable) {
  /**
   * A value of each entry.
   *
   * @param value that of the first one
   * @param common whether the others have the same
   */
  public record Shared<T>(T value, boolean common) {
    private static <T> Shared<T> of(List<T> values, Function<T, Object> sameness) {
      return new Shared<>(values.getFirst(), values.stream().map(sameness).distinct().count() == 1);
    }

    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Shared[common=" + common + "]";
    }
  }

  /**
   * Something that may be for some of the entries only.
   *
   * @param count how many
   */
  public record Offered<T>(T value, int count) {
    /** Describes the number only. */
    @Override
    public String toString() {
      return "Offered[" + count + "]";
    }
  }

  /**
   * A property of some of the entries, or of all.
   *
   * @param property as the first one that has it; its value is empty if the others have another
   * @param count how many entries have it
   * @param common whether those that have it have the same value
   */
  public record SharedProperty(Property property, int count, boolean common) {}

  public SeveralModel {
    entries = List.copyOf(entries);
    states = List.copyOf(states);
    priorities = List.copyOf(priorities);
    tags = List.copyOf(tags);
    offeredTags = List.copyOf(offeredTags);
    properties = List.copyOf(properties);
    addable = List.copyOf(addable);
  }

  /** Whether nothing can be changed. */
  public boolean isLocked() {
    return locked == entries.size();
  }

  /**
   * Reads entries. Not on the JavaFX Application Thread.
   *
   * @param entries at least one
   */
  public static SeveralModel of(
      List<SelectedEntry> entries, SessionState session, Messages messages) {
    Background.requireBackground();
    List<InspectorModel> each =
        entries.stream().map(entry -> InspectorModel.of(entry, session, messages)).toList();
    Map<String, SharedProperty> properties = new LinkedHashMap<>();
    for (InspectorModel one : each) {
      for (Property property : one.properties()) {
        if (property.origin().isEmpty()) {
          properties.merge(
              Settings.propertyKey(property.key()),
              new SharedProperty(property, 1, true),
              SeveralModel::both);
        }
      }
    }
    Map<String, Property> addable = new LinkedHashMap<>();
    for (InspectorModel one : each) {
      for (Property property : one.addable()) {
        String key = Settings.propertyKey(property.key());
        if (!properties.containsKey(key)) {
          addable.putIfAbsent(key, property);
        }
      }
    }
    return new SeveralModel(
        entries,
        session.hasInvalidPreferences()
            ? entries.size()
            : (int) each.stream().filter(one -> !one.obstacles().isEmpty()).count(),
        Shared.of(
            each.stream().map(InspectorModel::state).toList(),
            state -> state.map(KeywordMark::word)),
        counted(each, InspectorModel::states, KeywordMark::word),
        Shared.of(each.stream().map(InspectorModel::priority).toList(), priority -> priority),
        counted(each, InspectorModel::priorities, PriorityChoice::value).stream()
            .sorted(Comparator.comparingInt(one -> one.value().value()))
            .toList(),
        counted(each, InspectorModel::ownTags, TagMark::name),
        offeredTags(entries.stream().map(SelectedEntry::info).toList()),
        dates(each, InspectorModel::scheduled),
        dates(each, InspectorModel::deadline),
        new ArrayList<>(properties.values()),
        new ArrayList<>(addable.values()));
  }

  /** Returns the tags to choose from for some entries: those of their files, each once. */
  public static List<TagSettings.Offered> offeredTags(List<EntryInfo> entries) {
    Map<String, TagSettings.Offered> offered = new LinkedHashMap<>();
    entries.stream()
        .map(EntryInfo::file)
        .distinct()
        .flatMap(file -> file.settings().tags().offered().stream())
        .forEach(tag ->
            offered.merge(
                tag.tag(), tag, (before, now) -> before.key().isPresent() ? before : now));
    return List.copyOf(offered.values());
  }

  private static SharedProperty both(SharedProperty before, SharedProperty one) {
    boolean common = before.common() && before.property().value().equals(one.property().value());
    return new SharedProperty(
        common ? before.property() : before.property().with(""),
        before.count() + one.count(),
        common);
  }

  private static Shared<Optional<DateMark>> dates(
      List<InspectorModel> each, Function<InspectorModel, Optional<DateMark>> date) {
    return Shared.of(each.stream().map(date).toList(), mark -> mark.map(DateMark::text));
  }

  /** Counts for how many entries each value is, in the order in which they are met. */
  private static <T> List<Offered<T>> counted(
      List<InspectorModel> each,
      Function<InspectorModel, ? extends Collection<T>> values,
      Function<T, Object> sameness) {
    Map<Object, T> first = new LinkedHashMap<>();
    Map<Object, Integer> counts = new HashMap<>();
    for (InspectorModel one : each) {
      // An entry may have a tag twice.
      Map<Object, T> own =
          values.apply(one).stream()
              .collect(
                  Collectors.toMap(
                      sameness, value -> value, (value, _) -> value, LinkedHashMap::new));
      own.forEach((key, value) -> {
        first.putIfAbsent(key, value);
        counts.merge(key, 1, Integer::sum);
      });
    }
    return first.entrySet().stream()
        .map(one -> new Offered<>(one.getValue(), counts.get(one.getKey())))
        .toList();
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "SeveralModel[" + entries.size() + "]";
  }
}
