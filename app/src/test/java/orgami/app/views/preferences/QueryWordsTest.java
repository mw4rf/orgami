package orgami.app.views.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.app.views.preferences.QueryWords.Match;

/** What people type, what they find first, and the extra words of the bundles that lead there. */
class QueryWordsTest {
  /** What is typed, the key that comes first, and keys that are among the first three. */
  private static final Map<Language, String> QUERIES =
      Map.of(
          Language.FRENCH,
          """
          semaine = agenda.week_start
          fin de semaine = calendar.weekend_days, calendar.shade_weekends
          horloge = dates.clock
          interligne = ui.fonts.page_line_spacing, ui.fonts.editor_line_spacing
          bannière = notifications.banner
          silence = notifications.quiet_hours, notifications.sound
          séparateur = report.csv_separator
          pas du glissement = calendar.gestures.drag_step_minutes, calendar.gestures.fine_step_minutes
          couleur du calendrier = agenda.color_by
          enregistrement automatique = editor.autosave_seconds, editor.save_on_focus_loss
          mode sombre = ui.theme
          clignoter = editor.caret_blink
          fermeture des parenthèses = editor.auto_pair
          durée par défaut = agenda.default_event_minutes
          pousser = git.push
          glisser = calendar.gestures.drag_entries, calendar.gestures.drag_step_minutes
          bandeau = ui.strip.side, notifications.banner
          colorer = agenda.color_by
          son = notifications.sound
          ics = calendar.ics, ical.enabled
          barré = lists.done_style, calendar.entries.done_look
          démarrage = ui.start_page, calendar.default_view
          retour à la ligne = ui.page.keep_line_breaks, editor.wrap
          début de semaine = agenda.week_start
          org-log-done = log.done
          30 minutes = calendar.gestures.drag_step_minutes
          police = ui.fonts.interface, ui.fonts.monospace, ui.fonts.editor
          12 heures = dates.clock
          arrondi = clock.rounding_minutes
          week-end = calendar.week.show_weekends, calendar.weekend_days
          weekend = calendar.week.show_weekends
          numéros de semaine = calendar.month.week_numbers
          numéros de lignes = editor.line_numbers
          largeur du texte = editor.text_width
          csv = report.csv_separator, report.csv_byte_order_mark
          thème = ui.theme
          langue = ui.language
          vim = editor.keymap
          excel = report.csv_byte_order_mark, report.csv_separator
          premier jour de la semaine = agenda.week_start
          lundi = agenda.week_start
          taille de police = ui.font_scale
          zoom = ui.font_scale
          anglais = ui.language
          format de date = dates.format
          heures de travail = agenda.day_start_hour
          jours fériés = ical.include_holidays, agenda.holiday[].name, agenda.holiday[].date
          congé = agenda.holiday[].name
          synchronisation = git.enabled
          github = git.enabled
          sauvegarde automatique = editor.autosave_seconds
          annuler = edit.undo_levels
          supprimer = edit.confirm_delete
          confirmation = edit.confirm_delete
          archiver = workspace.archives, archive.location
          déplacer = calendar.gestures.drag_entries, refile.position
          modèle = capture.default_template
          brouillon = capture.keep_draft
          raccourci clavier = ui.global_capture_shortcut
          raccourci global = ui.global_capture_shortcut
          barre des menus = ui.menu_bar_item
          icône = ui.menu_bar_item
          hamburger = ui.menu.form
          masquer les menus = ui.menu.form
          notification = notifications.most_at_once, ui.notifications, notifications.show_title
          rappel = agenda.deadline_past_days
          alerte = agenda.deadline_warning_days
          confidentialité = notifications.show_title
          note du jour = notes.daily.mode
          humeur = notes.daily.properties
          lecture continue = ui.journal.stream_order
          journal = notes.daily.mode
          rétroliens = ui.page.links_here
          pièces jointes = attach.directory
          images = editor.inline_images, editor.image_width
          coloration syntaxique = editor.highlight_code
          tableur = report.csv_separator
          répertoire = workspace.roots
          lecture seule = workspace.archives
          récurrence = todo.repeat_to_state
          échéance = capture.template[].deadline
          échéance en retard = agenda.deadline_past_days
          priorité = priorities.highest
          étiquettes = tags.group[].tags
          tags = tags.persistent
          héritage = tags.inherit
          mots-clés = diagnostics.not_keywords
          chronomètre = log.clock_out_note
          pointage = log.clock_out_note
          indentation = editor.tab_indents_lists
          tabulation = editor.tab_indents_lists
          puces = editor.continue_lists
          cases à cocher = todo.enforce_checkbox_dependencies, checkboxes.hierarchical
          presse-papiers = editor.kills_to_clipboard
          majuscules = editor.search_case
          curseur = editor.caret_blink, editor.highlight_current_line
          barre latérale = ui.sidebar.groups
          couleurs = ui.palette
          css = ui.user_stylesheet
          page d'accueil = ui.start_page
          onglets = ui.tabs
          barre d'état = ui.status_items
          graphique = lists.habit_graph
          habitude = lists.habit_graph
          projet = projects.match
          emacs = emacs.lock_files, editor.keymap
          uuid = notes.file_id
          identifiant = notes.file_id
          tiroir = editor.fold_drawers, log.into_drawer
          logbook = editor.fold_drawers
          encodage = report.csv_byte_order_mark
          icloud = calendar.system_events
          google agenda = calendar.system_events
          doublons = agenda.skip_scheduled_if_deadline_is_shown, calendar.merge_duplicates
          dédupliquer = calendar.merge_duplicates
          abonnement = calendar.subscription[].url
          calendrier distant = calendar.subscription[].url
          application rappels = calendar.system_reminders
          double-clic = calendar.gestures.double_click_creates
          heure actuelle = calendar.hours.show_now
          numéro de semaine = calendar.month.week_numbers
          tri = view[].block[].sort, lists.default_sort
          trier = ui.sidebar.categories_order
          simulation = safety.dry_run
          dépendances = todo.enforce_dependencies
          sous-tâches = todo.enforce_dependencies
          aperçu = notes.daily.preview_lines, capture.show_preview
          recherche = tags.group_search, search.kind
          palette de commandes = command_palette.show
          conflit = emacs.lock_files
          batterie = workspace.poll_seconds
          gris = calendar.hours.shade_outside
          marges = ui.focus_width
          synchroniser = git.enabled
          nuit = ui.theme
          afficher les images = editor.inline_images
          chemin relatif = links.file_paths
          inspecteur = ui.inspector.sections
          wiki = notes.roots
          compact = ui.density
          demain = dates.start_on
          am pm = dates.clock
          notes hebdomadaires = notes.weekly.mode
          format de l'heure = dates.clock
          plus grand = ui.font_scale
          panneaux = ui.layout
          couleur = ui.palette
          vue par défaut = calendar.default_view
          exporter = ical.enabled
          événements = agenda.default_event_minutes
          requête = view[].block[].query
          dossier = workspace.roots
          fichiers récents = ui.sidebar.recent_count
          point-virgule = report.csv_separator
          guillemets = editor.auto_pair
          lien = ids.link_with_id
          souris = calendar.gestures.drag_entries
          date limite = calendar.hours.deadlines
          année = dates.prefer_future
          au lancement = ui.start_page
          accueil = ui.start_page
          journalisation = log.done
          habitudes = lists.habit_graph
          verrou = emacs.lock_files
          mentions = links.mentions_shown
          taille = workspace.max_file_size_kb, ui.font_scale
          touche = todo.keyword.<name>.key
          heure = dates.clock
          clic = lists.keyword_click
          raccourcis de date = dates.shortcuts
          boutons de date = dates.shortcuts
          demain = dates.start_on, dates.shortcuts
          majuscules = editor.search_case, search.case
          sensible à la casse = editor.search_case, search.case
          accents = search.ignore_accents
          diacritiques = search.ignore_accents
          ne pas déranger = notifications.quiet_hours
          nuit = ui.theme, notifications.quiet_hours
          snooze = notifications.snooze
          rappeler plus tard = notifications.snooze
          reporter = agenda.scheduled_past_days, notifications.snooze
          alarme = ical.alarm_minutes
          sonnerie = ical.alarm_minutes
          description = ical.description
          confidentialité = notifications.show_title, ical.description
          démarrer le chronomètre = clock.in_state
          changer d’état = lists.keyword_click, clock.in_state, clock.out_state
          en pause = clock.out_state
          quitter = clock.at_quit
          chronomètre oublié = clock.at_quit
          mémoriser = refile.remember_recent
          titres récents = refile.recent_count, refile.remember_recent
          """,
          Language.ENGLISH,
          """
          week = agenda.week_start, calendar.week.style
          first day of the week = agenda.week_start
          start of the week = agenda.week_start
          Monday = agenda.week_start
          weekend = calendar.week.show_weekends, calendar.weekend_days
          week numbers = calendar.month.week_numbers
          week number = calendar.month.week_numbers
          dark mode = ui.theme
          theme = ui.theme, ui.palette
          color = ui.palette
          colour = ui.palette
          colors = ui.palette
          font = ui.fonts.interface, ui.fonts.monospace, ui.fonts.editor
          font size = ui.font_scale
          zoom = ui.font_scale
          line spacing = ui.fonts.page_line_spacing, ui.fonts.editor_line_spacing
          spacing = ui.density, ui.fonts.page_line_spacing
          word wrap = editor.wrap
          wrap = editor.wrap
          line numbers = editor.line_numbers
          text width = editor.text_width
          margins = ui.focus_width
          autosave = editor.autosave_seconds, editor.save_on_focus_loss
          auto save = editor.autosave_seconds
          save = editor.save_on_focus_loss
          blink = editor.caret_blink
          cursor = editor.caret, editor.caret_blink
          brackets = editor.auto_pair
          parentheses = editor.auto_pair
          quotes = editor.fold_blocks
          startup = ui.start_page, calendar.default_view
          start page = ui.start_page
          home page = ui.start_page
          launch = ui.start_page
          strikethrough = lists.done_style, calendar.entries.done_look
          banner = notifications.banner
          sound = notifications.sound
          mute = notifications.sound
          silence = notifications.sound, notifications.quiet_hours
          notifications = ui.notifications
          reminder = reminder[].all_day_at, ui.notifications
          privacy = notifications.show_title
          separator = report.csv_separator
          semicolon = report.csv_separator
          csv = report.csv_separator, report.csv_byte_order_mark
          excel = report.csv_byte_order_mark, report.csv_separator
          ics = calendar.ics, ical.enabled
          icalendar = calendar.ics
          google calendar = calendar.system_events
          duplicates = agenda.skip_scheduled_if_deadline_is_shown, calendar.merge_duplicates
          deduplicate = calendar.merge_duplicates
          webcal = calendar.subscription[].url
          remote calendar = calendar.subscription[].url
          apple reminders = calendar.system_reminders
          icloud = calendar.system_events
          holidays = ical.include_holidays, agenda.holiday[].name, agenda.holiday[].date
          clock = dates.clock
          24 hours = dates.clock
          am pm = dates.clock
          date format = dates.format
          12 hours = dates.clock
          language = ui.language
          French = ui.language
          drag = calendar.gestures.drag_entries, calendar.gestures.drag_step_minutes
          drag step = calendar.gestures.drag_step_minutes
          30 minutes = calendar.gestures.drag_step_minutes
          snap = calendar.gestures.drag_step_minutes
          default duration = agenda.default_event_minutes
          working hours = agenda.day_start_hour
          push = git.push
          pull = git.pull
          sync = git.enabled
          git = git.enabled, git.repository
          github = git.enabled
          backup = safety.backup_keep_count, safety.backup_keep_days
          restore = safety.backup_keep_days
          undo = edit.undo_levels
          delete = edit.confirm_delete
          confirm = edit.confirm_delete
          archive = workspace.archives, archive.location
          refile = log.refile, refile.targets[].scope
          inbox = capture.suggest
          draft = capture.keep_draft
          global hotkey = ui.global_capture_shortcut
          hotkey = ui.global_capture_shortcut
          shortcut = ui.global_capture_shortcut
          menu bar = ui.menu_bar_item
          tray = ui.menu_bar_item
          icon = ui.menu_bar_item
          hamburger = ui.menu.form
          menu button = ui.menu.form
          daily note = notes.daily.mode
          roll over = notes.daily.carry_over
          mood = notes.daily.properties
          anniversary = ui.journal.on_this_day
          journal = notes.daily.mode
          backlinks = ui.page.links_here
          links = ids.link_with_id
          attachments = attach.directory
          images = editor.inline_images, editor.image_width
          syntax highlighting = editor.highlight_code
          spreadsheet = report.csv_separator
          encoding = report.csv_byte_order_mark
          directory = workspace.roots
          folder = workspace.roots
          read-only = workspace.archives
          recurring = todo.repeat_to_state
          overdue = agenda.deadline_past_days
          deadline = capture.template[].deadline
          priority = priorities.highest
          tags = tags.group[].tags
          labels = tags.persistent
          inherit = archive.inherited_tags
          keywords = diagnostics.not_keywords
          time tracking = agenda.log_mode
          timer = log.clock_out_note
          rounding = clock.rounding_minutes
          indent = format.adapt_indentation
          tab = ui.tabs
          bullets = editor.continue_lists
          checkbox = todo.enforce_checkbox_dependencies, checkboxes.hierarchical
          clipboard = editor.kills_to_clipboard
          copy paste = editor.kills_to_clipboard
          case sensitive = editor.search_case
          vim = editor.keymap
          emacs = emacs.lock_files, editor.keymap
          css = ui.user_stylesheet
          sidebar = ui.sidebar.groups
          status bar = ui.status_items
          tabs = ui.tabs, editor.tab_writes
          toolbar = ui.header_views
          habit = lists.habit_graph
          stuck project = projects.next_keywords
          uuid = notes.file_id
          drawer = editor.fold_drawers
          logbook = editor.fold_drawers
          tomorrow = dates.start_on
          double click = calendar.gestures.double_click_creates
          now = calendar.hours.show_now
          current time = calendar.hours.show_now
          sort = view[].block[].sort, lists.default_sort
          group by = view[].block[].group_by
          dry run = safety.dry_run
          dependencies = todo.enforce_dependencies
          subtasks = todo.enforce_dependencies
          preview = notes.daily.preview_lines
          search = tags.group_search, search.kind
          command palette = command_palette.show
          lock = property[].read_only
          battery = workspace.poll_seconds
          grey = lists.done_style
          density = ui.density
          compact = ui.density
          wiki = notes.roots
          org-log-done = log.done
          org-startup-folded = ui.page.sections
          week_start = agenda.week_start
          pinned = ui.sidebar.groups
          recent files = ui.sidebar.recent_count
          column = view[].block[].columns
          year = notes.yearly.mode
          weekly = notes.weekly.mode
          always on top = ui.strip.on_top
          caret = editor.caret_blink
          stars = editor.hide_leading_stars
          overlap = calendar.hours.max_columns
          heat map = calendar.year.steps
          colours = ui.palette
          default view = calendar.default_view
          export = ical.enabled
          events = agenda.default_event_minutes
          query = view[].block[].query
          recent = refile.recent_count, refile.remember_recent
          mouse = calendar.gestures.drag_entries
          due date = lists.soon_days
          month = notes.monthly.mode
          size = ui.font_scale
          key = editor.keymap
          click = lists.keyword_click
          mentions = links.mentions_shown
          folding = editor.fold_drawers
          date shortcuts = dates.shortcuts
          next week = dates.shortcuts
          tomorrow = dates.start_on, dates.shortcuts
          capital letters = editor.search_case, search.case
          case sensitive = editor.search_case, search.case
          accents = search.ignore_accents
          diacritics = search.ignore_accents
          do not disturb = notifications.quiet_hours
          snooze = notifications.snooze
          remind me later = notifications.snooze
          alarm = ical.alarm_minutes
          ring = ical.alarm_minutes
          description = ical.description
          privacy = notifications.show_title, ical.description
          switch state = clock.in_state, clock.out_state
          start clock = clock.in_state
          paused = clock.out_state
          quit = clock.at_quit
          forgotten clock = clock.at_quit
          remember = refile.remember_recent
          recent headings = refile.recent_count, refile.remember_recent
          """);

  /** What is typed to find the page of the settings file, which shows no key. */
  private static final Map<Language, List<String>> SETTINGS_FILE =
      Map.of(
          Language.FRENCH,
          List.of(
              "exporter",
              "importer",
              "réglages",
              "sauvegarde",
              "autre ordinateur",
              "fichier de réglages"),
          Language.ENGLISH,
          List.of("export", "import", "settings file", "backup", "another computer"));

  private static final Path BUNDLES = Path.of("src", "main", "resources", "orgami", "app", "i18n");

  @ParameterizedTest
  @EnumSource
  void whatPeopleTypeFindsWhatTheyWant(Language language) {
    SettingSearch search =
        new SettingSearch(
            Catalog.searched(new Host(Place.MENU_BAR, OperatingSystem.MACOS)),
            Messages.load(language));
    List<String> wrong = new ArrayList<>();
    for (String line : QUERIES.get(language).lines().toList()) {
      String[] parts = line.split(" = ");
      List<String> wanted = List.of(parts[1].split(", "));
      List<String> found =
          search.find(parts[0], _ -> true).stream()
              .limit(3)
              .map(hit -> hit.setting().key())
              .toList();
      if (found.isEmpty()
          || !found.getFirst().equals(wanted.getFirst())
          || !found.containsAll(wanted)) {
        wrong.add(line + ", but found " + found);
      }
    }
    assertEquals("", String.join("\n", wrong));
  }

  @ParameterizedTest
  @EnumSource
  void thePageOfTheSettingsFileIsFoundByWhatItIsFor(Language language) {
    SettingSearch search =
        new SettingSearch(
            Catalog.searched(new Host(Place.MENU_BAR, OperatingSystem.MACOS)),
            Messages.load(language));
    for (String typed : SETTINGS_FILE.get(language)) {
      List<String> found =
          search.find(typed, _ -> true).stream()
              .filter(hit -> hit.setting().isKeyless())
              .map(hit -> hit.setting().page().id())
              .toList();
      assertEquals(List.of("files/settings-file"), found, typed);
    }
  }

  // --- How a word is found ---------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    // At the beginning of a word, never inside one.
    "FRENCH, son, un son bref, WHOLE",
    "FRENCH, son, alerte sonore, BEGINNING",
    "FRENCH, son, une personne en saison, NONE",
    "FRENCH, week-end, le weekend, WHOLE",
    "FRENCH, weekend, le week-end, WHOLE",
    "FRENCH, 30, 30 minutes, WHOLE",
    "FRENCH, 30, 300 minutes, NONE",
    "FRENCH, coeur, au cœur, WHOLE",
    // The endings.
    "FRENCH, semaines, la semaine, WHOLE",
    "FRENCH, dossiers, un dossier, WHOLE",
    "FRENCH, terminée, terminés, WHOLE",
    "FRENCH, clignoter, il clignote, WHOLE",
    "FRENCH, glisser, le glissement, NONE",
    "FRENCH, notes, ne pas noter, NONE",
    "ENGLISH, weeks, a week, WHOLE",
    "ENGLISH, entry, two entries, WHOLE",
    "ENGLISH, closing, close, WHOLE",
    "ENGLISH, close, closed, WHOLE",
    "ENGLISH, folding, folded, WHOLE",
    "ENGLISH, theme, all of them, NONE",
    // An accent that is typed.
    "FRENCH, barre, texte barré, WHOLE",
    "FRENCH, barré, texte barré, WHOLE",
    "FRENCH, barré, la barre, OTHER_ACCENT"
  })
  void aWordIsFound(Language language, String typed, String text, Match match) {
    QueryWords words = QueryWords.of(typed, language);
    assertEquals(match, words.in(FoldedText.of(text), words.all().getFirst()));
  }

  @ParameterizedTest
  @CsvSource({
    "FRENCH, pas du glissement, pas glissement",
    "FRENCH, l’heure de fin, heure fin",
    "FRENCH, de la, de la",
    "FRENCH, « semaine », semaine",
    "ENGLISH, the start of a week, start week",
    "ENGLISH, org-log-done, org-log-done",
    "ENGLISH, agenda.week_start, agenda.week_start",
    "ENGLISH, view[].key, view[].key",
    "ENGLISH, Close the window..., close window"
  })
  void theWordsOfWhatIsTyped(Language language, String typed, String words) {
    assertEquals(
        words,
        QueryWords.of(typed, language).all().stream()
            .map(FoldedText::folded)
            .collect(Collectors.joining(" ")));
  }

  @Test
  void whatIsFoundIsMarked() {
    QueryWords words = QueryWords.of("semaines de fin", Language.FRENCH);
    String text = "À la fin d’une semaine";
    assertEquals(
        List.of("fin", "semaine"),
        words.ranges(FoldedText.of(text)).stream()
            .map(range -> text.substring(range.start(), range.end()))
            .toList());
  }

  // --- The extra words -------------------------------------------------------

  private static Set<String> wordsKeys(Language language) throws IOException {
    String name = language == Language.FRENCH ? "messages_fr" : "messages_en";
    Properties texts = new Properties();
    try (Reader file = Files.newBufferedReader(BUNDLES.resolve(name + ".properties"))) {
      texts.load(file);
    }
    return texts.stringPropertyNames().stream()
        .filter(key -> key.matches("preferences\\.(field|page)\\..*\\.words"))
        .collect(Collectors.toCollection(TreeSet::new));
  }

  private static List<Setting> everywhere() {
    return Stream.of(Place.values())
        .flatMap(
            place -> Stream.of(OperatingSystem.values()).map(system -> new Host(place, system)))
        .flatMap(host -> Catalog.searched(host).stream())
        .filter(setting -> setting.wordsKey().isPresent())
        .toList();
  }

  @Test
  void theExtraWordsAreThoseOfFieldsAndPagesInBothLanguages() throws IOException {
    Set<String> french = wordsKeys(Language.FRENCH);
    assertFalse(french.isEmpty());
    assertEquals(french, wordsKeys(Language.ENGLISH));
    Set<String> unknown = new TreeSet<>(french);
    everywhere().forEach(setting -> unknown.remove(setting.wordsKey().orElseThrow()));
    assertEquals(Set.of(), unknown);
  }

  /** All of them, without exception; the shortcut of a command is no field, and has none. */
  @Test
  void everyFieldHasExtraWords() throws IOException {
    Set<String> withWords = wordsKeys(Language.ENGLISH);
    Set<String> without = new TreeSet<>();
    for (Setting setting : everywhere()) {
      if (!withWords.contains(setting.wordsKey().orElseThrow())) {
        without.add(setting.key());
      }
    }
    assertEquals(Set.of(), without);
  }

  @ParameterizedTest
  @EnumSource
  void noExtraWordIsEmptyRepeatedOrInTheTitle(Language language) {
    Messages messages = Messages.load(language);
    // A field may have another title on another system.
    Map<String, Set<FoldedText>> titles =
        everywhere().stream()
            .collect(
                Collectors.groupingBy(
                    Setting::key,
                    Collectors.mapping(
                        setting -> FoldedText.of(setting.title(messages)), Collectors.toSet())));
    Set<String> wrong = new TreeSet<>();
    for (Setting setting : everywhere()) {
      Set<String> seen = new HashSet<>();
      for (String phrase : setting.words(messages)) {
        QueryWords words = QueryWords.of(phrase, language);
        if (words.all().isEmpty()
            || !seen.add(FoldedText.of(phrase).folded())
            || titles.get(setting.key()).stream()
                .allMatch(title ->
                    words.all().stream().allMatch(word -> words.in(title, word).isFound()))) {
          wrong.add(setting.key() + ": " + phrase);
        }
      }
    }
    assertEquals(Set.of(), wrong);
  }

  @Test
  void aResultSaysWhichExtraWordItWasFoundBy() {
    SettingSearch.Hit hit =
        new SettingSearch(
                Catalog.settings(new Host(Place.MENU_BAR, OperatingSystem.MACOS)),
                Messages.load(Language.ENGLISH))
            .find("dark mode", _ -> true)
            .getFirst();
    assertEquals("ui.theme", hit.setting().key());
    FoldedText excerpt = hit.excerpt().orElseThrow();
    assertEquals("Related words: dark mode", excerpt.text());
    assertFalse(hit.words().ranges(excerpt).isEmpty());
  }
}
