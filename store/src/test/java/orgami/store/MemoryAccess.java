package orgami.store;

import java.io.IOException;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.List;

/** The owner and the access list of a file of Windows, in memory. */
final class MemoryAccess implements AclFileAttributeView {
  record Person(String name) implements UserPrincipal {
    @Override
    public String getName() {
      return name;
    }
  }

  static final Person USER = new Person("user");
  static final Person TEAM = new Person("team");

  /** What the system does when a list or an owner is set. */
  enum Habit {
    OBEYS,
    REFUSES_LISTS,
    REFUSES_OWNERS,
    /** What the directory hands on is added to the list. */
    MERGES
  }

  private final List<AclEntry> inherited;
  private final Habit habit;
  private UserPrincipal owner = USER;
  private List<AclEntry> list;

  /** How often something was set. */
  int changes;

  MemoryAccess(List<AclEntry> inherited, Habit habit) {
    this.inherited = List.copyOf(inherited);
    this.habit = habit;
    this.list = this.inherited;
  }

  static AclEntry allow(Person person, AclEntryPermission... permissions) {
    return AclEntry.newBuilder()
        .setType(AclEntryType.ALLOW)
        .setPrincipal(person)
        .setPermissions(permissions)
        .build();
  }

  @Override
  public String name() {
    return "acl";
  }

  @Override
  public UserPrincipal getOwner() {
    return owner;
  }

  @Override
  public void setOwner(UserPrincipal owner) throws IOException {
    if (habit == Habit.REFUSES_OWNERS) {
      throw new IOException("a privilege is not held");
    }
    this.owner = owner;
    changes++;
  }

  @Override
  public List<AclEntry> getAcl() {
    return list;
  }

  @Override
  public void setAcl(List<AclEntry> entries) throws IOException {
    if (habit == Habit.REFUSES_LISTS) {
      throw new IOException("access denied");
    }
    List<AclEntry> all = new ArrayList<>(entries);
    if (habit == Habit.MERGES) {
      all.addAll(inherited);
    }
    list = List.copyOf(all);
    changes++;
  }
}
