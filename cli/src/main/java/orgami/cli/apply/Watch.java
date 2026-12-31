package orgami.cli.apply;

import java.util.Optional;

/** Something that keeps what an operation answered last, for the report. */
interface Watch {
  /** Empty if the operation was not asked: the file or the entry was the obstacle. */
  Optional<Watched.Answer> last();
}
