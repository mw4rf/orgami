// tomlj publishes no module descriptor, only an automatic module name (DEP-012). The packaging
// gives
// it one, because jlink links no automatic module.
@SuppressWarnings("requires-automatic")
module orgami.engine {
  requires orgami.orgcore;
  requires orgami.store;
  requires org.tomlj;

  exports orgami.engine.preferences;
}
