package orgami.app.write;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.EnsureId;
import orgami.engine.operations.InsertHeading;
import orgami.engine.operations.NewEntry;
import orgami.engine.operations.PropertyHolder;
import orgami.orgcore.tree.StructureDigest.Property;

class ChangeTest {
  /** The entry above a new one keeps its identifier, and is found by it. */
  @Test
  void aCapturedIdentifierIsNotThatOfTheEntryAbove() {
    CaptureEntry capture =
        new CaptureEntry(
            new CaptureEntry.Target.UnderSelected(),
            CaptureEntry.Position.FIRST,
            new NewEntry(
                Optional.empty(),
                Optional.empty(),
                "New",
                List.of(),
                Optional.empty(),
                Optional.empty(),
                List.of(new Property("ID", "x")),
                ""));
    assertFalse(Change.changesIdentifier(capture));
    assertTrue(Change.changesIdentifier(new EnsureId(PropertyHolder.ENTRY, "x")));
  }

  /** A heading right below a headline takes the drawer that was under it. */
  @Test
  void aHeadingBelowALineMayTakeTheIdentifier() {
    assertTrue(
        Change.changesIdentifier(
            new InsertHeading(new InsertHeading.Place.Below(0), false, false, "New")));
  }
}
