package orgami.app.journal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.journal.PageView.Where;
import orgami.app.links.LinkedFrom;
import orgami.app.links.PlaceNames;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.links.Backlinks;
import orgami.engine.notes.Notes;
import orgami.store.FileSnapshot;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The selected result as a page to read, with what links to it at the right. Nothing can be changed
 * in it: its pencil asks for the page itself. Used on the JavaFX Application Thread.
 */
final class FoundPreview extends HBox {
  private static final Log LOG = Log.of(FoundPreview.class);

  /** How many places that link here have a line; the others are counted. */
  private static final int LINKS = 6;

  private final Messages messages;
  private final Background.Slot reading;
  private final Background.Slot listing;
  private final PageView page;
  private final VBox links = new VBox();
  private Function<WorkspaceContent, Optional<Backlinks>> backlinks = _ -> Optional.empty();
  private BiConsumer<Path, Optional<EntryInfo>> onGo = (_, _) -> {};
  private Consumer<Path> onFile = _ -> {};
  private BiConsumer<FoundRow, PageRequest.Follow> onFollow = (_, _) -> {};
  private Consumer<LocalDate> onDay = _ -> {};
  private Consumer<FoundRow> onOpen = _ -> {};
  private BiConsumer<FoundRow, OptionalInt> onEdit = (_, _) -> {};

  /**
   * @param writable whether its file can be written
   */
  private record Read(PageContent page, boolean writable) {
    @Override
    public String toString() {
      return "Read[" + page + "]";
    }
  }

  /** What is shown, with the state that it is of; null for nothing. */
  private FoundRow row;

  private SessionState state;

  FoundPreview(Background background, Messages messages) {
    this.messages = messages;
    this.reading = background.slot();
    this.listing = background.slot();
    this.page = new PageView(messages);
    page.boxesDisabledProperty().set(true);
    page.editOfferedProperty().set(false);
    page.setOnRequest(request -> {
      if (row == null) {
        return;
      }
      switch (request) {
        case PageRequest.Follow follow -> onFollow.accept(row, follow);
        case PageRequest.GoToDay(LocalDate day) -> onDay.accept(day);
        case PageRequest.Edit(int offset) -> onEdit.accept(row, OptionalInt.of(offset));
        case PageRequest.Write _ -> onEdit.accept(row, OptionalInt.empty());
        case PageRequest.Toggle _, PageRequest.Mark _, PageRequest.Fold _ -> {}
      }
    });
    page.setMinWidth(0);
    HBox.setHgrow(page, Priority.ALWAYS);
    getStyleClass().add("found-preview");
    links.getStyleClass().add("found-links");
    getChildren().addAll(page, links);
  }

  /** Sets what knows the links to a place, once they are found in a state of the files. */
  void setBacklinks(Function<WorkspaceContent, Optional<Backlinks>> value) {
    backlinks = value;
  }

  /** Sets what goes to an entry or a file that links here. */
  void setOnGo(BiConsumer<Path, Optional<EntryInfo>> action) {
    onGo = action;
  }

  /** Sets what goes to the file of the result. */
  void setOnFile(Consumer<Path> action) {
    onFile = action;
  }

  void setOnFollow(BiConsumer<FoundRow, PageRequest.Follow> action) {
    onFollow = action;
  }

  /** Sets what goes to the day of a date of the text. */
  void setOnDay(Consumer<LocalDate> action) {
    onDay = action;
  }

  /** Sets what goes to the result itself, or to its file. */
  void setOnOpen(Consumer<FoundRow> action) {
    onOpen = action;
  }

  /** Sets what opens the result and has it edited from an offset of its file on. */
  void setOnEdit(BiConsumer<FoundRow, OptionalInt> action) {
    onEdit = action;
  }

  /**
   * Shows a result.
   *
   * @param wanted null for nothing
   */
  void show(FoundRow wanted, SessionState of, FoundWords words) {
    if (wanted == row && of == state) {
      return;
    }
    row = wanted;
    state = of;
    reading.cancel();
    if (wanted == null) {
      listing.cancel();
      page.setContent(null);
      links.getChildren().clear();
      return;
    }
    String name = words.title(wanted);
    // The page of a file has the title that it has elsewhere.
    String title = wanted.entry().isPresent() ? name : Notes.title(wanted.file());
    reading.submit(
        () ->
            new Read(
                wanted
                    .entry()
                    .map(entry ->
                        PageContent.of(
                            wanted.file(), entry, of.preferences(), messages, of.today()))
                    .orElseGet(() ->
                        PageContent.of(
                            wanted.file(), title, of.preferences(), messages, of.today())),
                Optional.ofNullable(of.content().files().get(wanted.file().file().path()))
                    .map(FileSnapshot::readOnlyReasons)
                    .filter(List::isEmpty)
                    .isPresent()),
        read -> {
          page.whereProperty()
              .set(
                  List.of(
                      new Where(
                          words.file(wanted), () -> onFile.accept(wanted.file().file().path())),
                      new Where(name, () -> onOpen.accept(wanted))));
          page.textWidthProperty().set(of.preferences().ui().page().textWidth());
          page.editOfferedProperty().set(read.writable());
          page.setContent(read.page());
        },
        failure -> LOG.error("A result could not be shown: {0}", LogValue.type(failure)));
    listLinks();
  }

  /** Lists what links here again: what links to what is found after each state of the files. */
  void listLinks() {
    if (row == null) {
      return;
    }
    FoundRow wanted = row;
    WorkspaceContent content = state.content();
    int limit = Math.min(LINKS, state.preferences().links().shown());
    PlaceNames names = PlaceNames.ofDays(state, messages);
    Optional<Backlinks> known = backlinks.apply(content);
    if (known.isEmpty()) {
      // It comes again when they are found.
      return;
    }
    listing.submit(
        () ->
            LinkedFrom.of(
                wanted
                    .entry()
                    .map(known.get()::to)
                    .orElseGet(() -> known.get().to(wanted.file().file().path())),
                content,
                names,
                limit),
        this::show,
        failure -> LOG.error("The links could not be listed: {0}", LogValue.type(failure)));
  }

  private void show(LinkedFrom from) {
    links.getChildren().clear();
    Label title =
        new Label(
            from.total() == 0
                ? messages.text("search.page.links.none")
                : messages.count("search.page.links", from.total()));
    title.getStyleClass().add("found-links-title");
    title.setWrapText(true);
    links.getChildren().add(title);
    from.rows().stream().map(this::link).forEach(links.getChildren()::add);
    int others = from.total() - from.rows().size();
    if (others > 0) {
      Label more = new Label(messages.count("backlinks.more", others));
      more.getStyleClass().add("found-links-more");
      links.getChildren().add(more);
    }
  }

  private Node link(LinkedFrom.Row from) {
    Hyperlink link = new Hyperlink(from.name());
    link.setAccessibleText(from.name() + ", " + from.place());
    link.setMinWidth(0);
    link.setOnAction(_ -> {
      link.setVisited(false);
      onGo.accept(from.file(), from.entry());
    });
    return link;
  }
}
