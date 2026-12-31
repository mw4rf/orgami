package orgami.app.shell;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.CapturePlace;
import orgami.app.model.CapturePlaces;
import orgami.app.model.FileNames;
import orgami.app.model.TypedDates;
import orgami.app.session.SessionState;
import orgami.app.views.CaptureSheet;
import orgami.app.views.CaptureSheet.Context;
import orgami.app.views.WriteBanners;
import orgami.app.work.Background;
import orgami.app.write.Capture;
import orgami.app.write.CaptureForm;
import orgami.app.write.CaptureForm.Missing;
import orgami.app.write.CaptureForm.Reading;
import orgami.app.write.DatePicker;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.app.write.Writer;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.preferences.CapturePreferences;
import orgami.engine.preferences.IdPreferences;
import orgami.store.GateVerdict;
import orgami.store.Preview;
import orgami.store.Refusal;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/**
 * The capture of a new entry: what the sheet holds is rehearsed after each change, and written with
 * the very request that was rehearsed. A sheet that is left is kept with what is typed in it, and
 * is there again at the next capture. Used on the JavaFX Application Thread.
 */
final class CaptureActions {
  /** Where the user is, for the choices that depend on it. */
  interface Surroundings {
    SessionState state();

    /** The entry that is selected, if there is one alone. */
    Optional<SelectedEntry> selected();

    /** The file that the middle pane shows, if it is one. */
    Optional<Path> shownFile();

    /**
     * Has the folder of a new file kept by the drive, if it is one that the preferences name for
     * notes: an attempt to create it may have failed halfway.
     *
     * @param then gets whether the file may be created
     */
    void keepFolder(Path file, Consumer<Boolean> then);

    void show(Path file);

    /** Something was written that nobody else is told of. */
    void wrote(Outcome.Finished finished);
  }

  private final MainWindow window;
  private final Writer writer;
  private final Messages messages;
  private final Surroundings surroundings;
  private final WriteBanners banners;
  private final Background.Slot slot;
  private Supplier<String> identifiers = () -> UUID.randomUUID().toString();
  private Optional<DatePicker> picker = Optional.empty();

  /** What is captured or was left; null if there is nothing to go on with. */
  private CaptureSheet sheet;

  private boolean open;
  private boolean here;
  private Optional<SelectedEntry> selected = Optional.empty();
  private Optional<Path> near = Optional.empty();
  private CapturePlaces places = CapturePlaces.EMPTY;

  /** The one that the entry gets, once there is one. */
  private String identifier;

  /** Whether a rehearsal is under way, and whether the form has changed since it began. */
  private boolean rehearsing;

  private boolean stale;

  /** What to do with the next rehearsal that is not stale, besides showing it. */
  private Wish wish = Wish.LOOK;

  private boolean writing;

  /** Whether the files or the preferences have changed since the write under way began. */
  private boolean outdated;

  /** Why the last wish was refused; it stays in sight until the user does something about it. */
  private Optional<String> refused = Optional.empty();

  private enum Wish {
    LOOK,
    WRITE,
    WRITE_ANYWAY
  }

  CaptureActions(
      MainWindow window,
      Writer writer,
      Background background,
      Messages messages,
      Surroundings surroundings) {
    this.window = window;
    this.writer = writer;
    this.messages = messages;
    this.surroundings = surroundings;
    // The sheet has a button of its own to write anyway.
    this.banners =
        new WriteBanners(
            messages,
            file -> FileNames.of(surroundings.state().content().roots(), file),
            (_, _) -> {});
    this.slot = background.slot();
  }

  void setDatePicker(DatePicker chosen) {
    picker = Optional.of(chosen);
  }

  /** Sets where the identifiers come from. */
  void setIdentifiers(Supplier<String> source) {
    identifiers = source;
  }

  /** The sheet, for tests; null if there is none. */
  CaptureSheet sheet() {
    return sheet;
  }

  /**
   * Opens the sheet.
   *
   * @param here whether the entry goes under the one that is selected
   */
  void start(boolean here) {
    start(here, Optional.empty());
  }

  /** Opens the sheet for an entry at a date. What was typed before stays, but for its date. */
  void start(PlannedDate date) {
    start(false, Optional.of(date));
  }

  private void start(boolean here, Optional<PlannedDate> date) {
    if (open) {
      return;
    }
    this.here = here;
    selected = surroundings.selected();
    near = selected.map(SelectedEntry::path).or(surroundings::shownFile);
    if (sheet == null) {
      sheet = newSheet();
    } else {
      sheet.show(context());
    }
    date.ifPresent(sheet::schedule);
    open();
    lookForPlaces();
  }

  /** Follows the files and the preferences. */
  void follow(SessionState state) {
    if (sheet == null) {
      return;
    }
    selected = selected.flatMap(entry -> CaptureForm.follow(entry, state.content()));
    if (open) {
      lookForPlaces();
      sheet.show(context());
      changed(wish);
    }
  }

  private CaptureSheet newSheet() {
    identifier = null;
    return new CaptureSheet(
        messages,
        context(),
        picker,
        new CaptureSheet.Owner() {
          @Override
          public void changed() {
            refused = Optional.empty();
            CaptureActions.this.changed();
          }

          @Override
          public void capture() {
            want(Wish.WRITE);
          }

          @Override
          public void captureAnyway() {
            want(Wish.WRITE_ANYWAY);
          }

          @Override
          public void leave() {
            CaptureActions.this.leave();
          }

          @Override
          public void restart() {
            CaptureActions.this.restart();
          }
        });
  }

  private void open() {
    open = true;
    refused = Optional.empty();
    window.sheets().open(sheet);
    changed();
  }

  private void close() {
    open = false;
    wish = Wish.LOOK;
    window.sheets().close(sheet);
  }

  private void leave() {
    if (writing) {
      return;
    }
    CaptureSheet left = sheet;
    close();
    if (!left.isTouched() || !preferences().keepDraft()) {
      sheet = null;
    }
  }

  private void restart() {
    if (writing) {
      return;
    }
    close();
    sheet = newSheet();
    open();
  }

  private CapturePreferences preferences() {
    return surroundings.state().preferences().capture();
  }

  private Context context() {
    SessionState state = surroundings.state();
    List<CapturePlace> recent =
        window.capturedProperty().get().stream().limit(preferences().recentCount()).toList();
    Stream<CapturePlace> inSight = near.map(file -> new CapturePlace(file, List.of())).stream();
    Optional<CapturePlace> suggested =
        (switch (preferences().suggest()) {
              case RECENT -> Stream.concat(recent.stream(), inSight);
              case CURRENT_FILE -> Stream.concat(inSight, recent.stream());
              case FIRST_FILE -> Stream.<CapturePlace>empty();
            })
            .filter(places::has)
            .findFirst()
            .or(places::first);
    return new Context(state, selected, here, places, recent, suggested);
  }

  private void lookForPlaces() {
    SessionState state = surroundings.state();
    slot.submit(
        () -> CapturePlaces.of(state.content()),
        found -> {
          places = found;
          if (open) {
            sheet.show(context());
            changed(wish);
          }
        },
        _ -> {});
  }

  // --- The rehearsal ---------------------------------------------------------

  private void want(Wish wanted) {
    if (!writing) {
      refused = Optional.empty();
      changed(wanted);
    }
  }

  private void changed() {
    changed(Wish.LOOK);
  }

  /** Reads the form and rehearses it; at most one rehearsal is under way. */
  private void changed(Wish wanted) {
    if (!open) {
      return;
    }
    if (writing) {
      outdated = true;
      return;
    }
    wish = wanted;
    SessionState state = surroundings.state();
    Optional<CaptureForm> form = sheet.form(identifier(state));
    Optional<Reading> reading =
        form.map(filled -> filled.read(state, new TypedDates(messages, state.today())));
    reading.ifPresent(sheet::explainTitle);
    Optional<Capture> capture = reading.flatMap(Reading::capture);
    if (capture.isEmpty()) {
      stale = rehearsing;
      wish = Wish.LOOK;
      String text =
          reading
              .flatMap(Reading::missing)
              .map(missing -> messages.text(key(missing)))
              .orElseGet(() -> messages.text("capture.missing.date"));
      sheet.showNoLines(text);
      sheet.offerAnyway(false);
      if (wanted != Wish.LOOK) {
        refused = Optional.of(text);
        reading.flatMap(Reading::missing).ifPresentOrElse(sheet::goTo, sheet::goToWrongDate);
      }
      sheet.explain(refused);
      return;
    }
    if (rehearsing) {
      stale = true;
      return;
    }
    rehearsing = true;
    stale = false;
    CaptureSheet asking = sheet;
    writer.rehearse(
        capture.get(),
        rehearsal -> {
          rehearsing = false;
          if (sheet != asking || !open) {
            stale = false;
            if (open) {
              changed();
            }
          } else if (stale) {
            stale = false;
            changed(wish);
          } else {
            rehearsed(rehearsal);
          }
        });
  }

  private static String key(Missing missing) {
    return "capture.missing." + missing.name().toLowerCase(Locale.ROOT);
  }

  private void rehearsed(Capture.Rehearsal rehearsal) {
    Wish wanted = wish;
    wish = Wish.LOOK;
    Optional<Capture.Ready> ready = rehearsal.ready();
    if (!(rehearsal.outcome() instanceof Outcome.Rehearsed(_, _, Preview preview))
        || !(preview instanceof Preview.Change(var diff, var verdict, var policy))
        || verdict instanceof GateVerdict.Refused) {
      sheet.showNoLines(messages.text("capture.preview.none"));
      sheet.offerAnyway(false);
      sheet.explain(text(rehearsal.outcome()));
      return;
    }
    sheet.showLines(diff);
    Optional<String> advice =
        policy.orElse(null) instanceof WritePolicy.Answer.Refuse(List<WritePolicy.Reason> reasons)
            ? Optional.of(banners.text(new Refusal.ByPolicy(reasons)))
            : Optional.empty();
    sheet.offerAnyway(advice.isPresent());
    sheet.explain(advice.or(() -> refused));
    if (wanted == Wish.WRITE_ANYWAY) {
      write(ready.orElseThrow().overridingPolicy());
    } else if (wanted == Wish.WRITE && advice.isEmpty()) {
      write(ready.orElseThrow());
    }
  }

  private Optional<String> text(Outcome outcome) {
    return outcome instanceof Outcome.Rehearsed(_, Path file, Preview.Change change)
        ? Optional.of(messages.text("write.dry-run.title") + "\n" + banners.lines(file, change))
        : banners.of(outcome).map(Banner::text);
  }

  // --- The write -------------------------------------------------------------

  private void write(Capture.Ready ready) {
    writing = true;
    outdated = false;
    sheet.setWaiting(true);
    Path file = ready.file();
    if (surroundings.state().content().files().containsKey(file)) {
      submit(ready);
      return;
    }
    surroundings.keepFolder(
        file,
        kept -> {
          if (kept) {
            submit(ready);
            return;
          }
          writing = false;
          sheet.setWaiting(false);
          refused =
              Optional.of(
                  messages.text(
                      "capture.folder.not-kept",
                      FileNames.of(surroundings.state().content().roots(), file.getParent())));
          sheet.explain(refused);
          sheet.requestFocus();
          if (outdated) {
            changed();
          }
        });
  }

  private void submit(Capture.Ready ready) {
    Optional<CapturePlace> chosen = sheet.chosenPlace();
    writer.write(
        ready,
        outcome -> {
          writing = false;
          sheet.setWaiting(false);
          if (outcome.goesOn() && outcome instanceof Outcome.Finished finished) {
            chosen.ifPresent(this::remember);
            close();
            sheet = null;
            tell(finished);
          } else if (outcome instanceof Outcome.Finished(_, _, var result, _)
              && (result instanceof WriteResult.ReplacedNotConfirmed)) {
            // The entry may be there: a second one must not come from this sheet by mistake.
            close();
            banners.of(outcome).ifPresent(window.banners()::show);
          } else {
            sheet.offerAnyway(
                outcome instanceof Outcome.Finished finished && finished.overriding().isPresent());
            refused = text(outcome);
            sheet.explain(refused);
            sheet.requestFocus();
            if (outdated) {
              // The lines in sight are those of before.
              changed();
            }
          }
        });
  }

  private void tell(Outcome.Finished finished) {
    surroundings.wrote(finished);
    // What is not as it should be is told in any case.
    Optional<Banner> trouble = banners.of(finished);
    trouble.ifPresent(window.banners()::show);
    switch (preferences().after()) {
      case NOTICE -> {
        if (trouble.isEmpty()) {
          window
              .banners()
              .show(
                  new Banner(
                      Banner.Tone.INFORMATION,
                      Banner.Subject.of(Banner.Subject.Kind.CAPTURE, finished.file()),
                      messages.text(
                          "capture.done",
                          places.name(new CapturePlace(finished.file(), List.of()))),
                      "",
                      List.of(
                          new Banner.Action(
                              messages.text("capture.show"),
                              () -> surroundings.show(finished.file())))));
        }
      }
      case SHOW -> surroundings.show(finished.file());
      case NOTHING -> {}
    }
  }

  private void remember(CapturePlace place) {
    window
        .capturedProperty()
        .set(
            Stream.concat(Stream.of(place), window.capturedProperty().get().stream())
                .distinct()
                .limit(CapturePlace.REMEMBERED)
                .toList());
  }

  // --- The identifier --------------------------------------------------------

  /**
   * The same one as long as the sheet is not written, so that the lines shown are those written.
   */
  private Optional<String> identifier(SessionState state) {
    IdPreferences ids = state.preferences().ids();
    if (ids.ensure() == IdPreferences.Ensure.NEVER) {
      return Optional.empty();
    }
    if (identifier == null || isTaken(cased(identifier, ids), state)) {
      identifier =
          CaptureForm.unused(identifiers, candidate -> isTaken(cased(candidate, ids), state));
    }
    return Optional.of(cased(identifier, ids));
  }

  private static boolean isTaken(String id, SessionState state) {
    return !state.content().index().withId(id).isEmpty();
  }

  private static String cased(String id, IdPreferences ids) {
    return ids.letterCase() == IdPreferences.LetterCase.UPPER
        ? id.toUpperCase(Locale.ROOT)
        : id.toLowerCase(Locale.ROOT);
  }
}
