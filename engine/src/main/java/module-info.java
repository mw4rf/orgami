// tomlj publishes no module descriptor, only an automatic module name (DEP-012). The packaging
// gives
// it one, because jlink links no automatic module.
@SuppressWarnings("requires-automatic")
module orgami.engine {
  requires transitive orgami.orgcore;
  requires transitive orgami.store;
  requires java.net.http;
  requires org.tomlj;

  exports orgami.engine.agenda;
  exports orgami.engine.calendars;
  exports orgami.engine.clock;
  exports orgami.engine.diagnostics;
  exports orgami.engine.editing.lists;
  exports orgami.engine.editing.structure;
  exports orgami.engine.editing.tables;
  exports orgami.engine.git;
  exports orgami.engine.history;
  exports orgami.engine.ical;
  exports orgami.engine.index;
  exports orgami.engine.journal;
  exports orgami.engine.links;
  exports orgami.engine.notes;
  exports orgami.engine.operations;
  exports orgami.engine.phrase;
  exports orgami.engine.preferences;
  exports orgami.engine.properties;
  exports orgami.engine.query;
  exports orgami.engine.reminders;
  exports orgami.engine.report;
  exports orgami.engine.settings;
  exports orgami.engine.settings.file;
  exports orgami.engine.sync;
  exports orgami.engine.view;
  exports orgami.engine.write;
}
