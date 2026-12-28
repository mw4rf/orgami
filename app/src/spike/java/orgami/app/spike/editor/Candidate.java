package orgami.app.spike.editor;

import java.util.function.Supplier;

/** The components compared for DEC-023. */
public enum Candidate {
  RICHTEXTAREA("incubator RichTextArea", RichTextAreaEditor::new),
  RICHTEXTFX("RichTextFX", RichTextFxEditor::new),
  INHOUSE("in-house", FlowEditor::new);

  private final String label;
  private final Supplier<OrgEditor> factory;

  Candidate(String label, Supplier<OrgEditor> factory) {
    this.label = label;
    this.factory = factory;
  }

  public String label() {
    return label;
  }

  public OrgEditor create() {
    return factory.get();
  }
}
