package orgami.app.shell;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import orgami.app.controls.BannerBar;
import orgami.app.editor.org.LinkText;
import orgami.app.editor.text.TextPoint;
import orgami.app.journal.PageRequest;
import orgami.app.journal.PageRow.BoxPlace;
import orgami.app.model.Banner;
import orgami.app.note.Passage;
import orgami.app.session.SessionState;
import orgami.app.write.Change;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.app.write.Writer;
import orgami.engine.links.Resolution.Found;
import orgami.engine.operations.ToggleCheckbox;

/**
 * What the boxes and the links of a page do, for each page of the window that has a {@code
 * PagePane}. Used on the JavaFX Application Thread.
 */
final class PageActions {
  private final Writer writer;
  private final EntryActions actions;
  private final LinkActions links;
  private final BannerBar banners;
  private final Supplier<SessionState> state;
  private final BiConsumer<Found, String> goTo;

  /**
   * @param goTo goes where a link leads, to read it, and says something there unless it is empty
   */
  PageActions(
      Writer writer,
      EntryActions actions,
      LinkActions links,
      BannerBar banners,
      Supplier<SessionState> state,
      BiConsumer<Found, String> goTo) {
    this.writer = writer;
    this.actions = actions;
    this.links = links;
    this.banners = banners;
    this.state = state;
    this.goTo = goTo;
  }

  /**
   * Checks a box or empties it, as the command of the editor does. The page has it once the file
   * has; a refusal is told as for every change.
   *
   * @param file the file of the page
   */
  void toggle(Path file, BoxPlace box) {
    if (!actions.available().get()) {
      return;
    }
    ToggleCheckbox operation = new ToggleCheckbox(box.item());
    box.entry()
        .ifPresentOrElse(
            entry -> actions.whenSettled(entry, now -> actions.submit(Change.of(now, operation))),
            () ->
                writer.save(
                    file,
                    requests -> requests.onFile(operation, file),
                    (Outcome outcome) -> actions.tell(outcome)));
  }

  /**
   * Goes where a link leads. What is not in the workspace is opened or refused as elsewhere.
   *
   * @param file the file of the page
   */
  void follow(Path file, PageRequest.Follow request) {
    Optional<Passage> holder =
        request
            .entry()
            .map(entry -> Passage.section(new SelectedEntry(entry)))
            .or(() -> state.get().content().outline(file).map(Passage::beforeFirstHeadline));
    holder.ifPresent(passage ->
        links.follow(
            passage,
            passage.text(),
            // The passage says where the attachments of its entry are.
            new LinkText(request.source(), request.link(), "", TextPoint.START, TextPoint.START),
            this::tell,
            goTo));
  }

  void tell(String text) {
    if (!text.isEmpty()) {
      Banner.Subject subject = new Banner.Subject(Banner.Subject.Kind.NOTE, Optional.empty(), text);
      banners.show(new Banner(Banner.Tone.INFORMATION, subject, text, "", List.of()));
    }
  }
}
