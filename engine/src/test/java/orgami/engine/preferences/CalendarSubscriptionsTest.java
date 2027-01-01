package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@code [[calendar.subscription]]}: what is wrong with a row is told at its place, and never with
 * the address, which is a secret.
 */
class CalendarSubscriptionsTest {
  private static final String SECRET = "Zqx";

  private static final String WHOLE =
      "expected a whole address, which starts with https:// or webcal://";
  private static final String SCHEME =
      "expected an address that starts with https://, webcal:// or webcals://, or with http:// if"
          + " allow_http is true";
  private static final String USER =
      "the address has a user name or a password, which orgami does not use";
  private static final String NOT_ENCRYPTED = "an http address is read only if allow_http is true";
  private static final String TWICE = "another calendar has the same address";

  private static PreferencesResult read(String text) {
    return new PreferencesReader().read(text);
  }

  private static String row(String lines) {
    return "[[calendar.subscription]]\n" + lines + "\n";
  }

  /** The address of each text has the word {@link #SECRET} in it. */
  private static void assertTold(String expected, String text) {
    List<String> told = read(text).errors().stream().map(PreferenceProblem::toString).toList();
    assertEquals(List.of(expected), told);
    assertFalse(told.toString().contains(SECRET), "the address is a secret");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://example.org/a.ics",
        "HTTPS://example.org",
        " https://example.org/a.ics ",
        "https://été.example.org/a.ics",
        "webcal://example.org:8443/a?key=Zqx&b=%20",
        "webcals://example.org/a",
        "https://[::1]/a",
        "https://example.org/a@b.ics",
        "https://example.org/a?user=a@b.test"
      })
  void anAddressIsKeptAsItIsWritten(String url) {
    PreferencesResult read = read(row("url = \"" + url + "\""));
    assertEquals(List.of(), read.problems());
    assertEquals(
        List.of(new CalendarSubscription(url, Optional.empty(), Optional.empty(), 60, false)),
        read.preferences().calendar().subscriptions());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        " ",
        "Zqx.ics",
        "example.org/Zqx.ics",
        "//example.org/Zqx.ics",
        "https:Zqx",
        "https:///Zqx.ics",
        "https://exa mple.org/Zqx",
        "https://example.org/Zqx|",
        "https://"
      })
  void anAddressIsWhole(String url) {
    assertTold(
        "line 2, column 9: calendar.subscription[0].url: " + WHOLE, row("  url = \"" + url + "\""));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "ftp://example.org/Zqx",
        "file:///Zqx.ics",
        "caldav://example.org/Zqx",
        "mailto:Zqx"
      })
  void anAddressHasASchemeOfCalendars(String url) {
    assertTold(
        "line 2, column 7: calendar.subscription[0].url: " + SCHEME, row("url = \"" + url + "\""));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://Zqx@example.org/a",
        "https://ann:Zqx@example.org/a",
        "webcal://ann:Zqx%@example.org/a",
        "https://ann:Z@Zqx@example.org/a",
        "http://:Zqx@example.org/a"
      })
  void anAddressHasNoUserAndNoPassword(String url) {
    assertTold(
        "line 2, column 7: calendar.subscription[0].url: " + USER, row("url = \"" + url + "\""));
  }

  @Test
  void anAddressWithoutEncryptionIsAskedFor() {
    String url = "url = \"http://example.org/Zqx\"\n";
    assertTold("line 2, column 7: calendar.subscription[0].url: " + NOT_ENCRYPTED, row(url));
    assertTold(
        "line 2, column 7: calendar.subscription[0].url: " + NOT_ENCRYPTED,
        row(url + "allow_http = false"));
    assertEquals(List.of(), read(row(url + "allow_http = true")).problems());
  }

  /** As they are fetched: the schemes of calendars are read as https. */
  @ParameterizedTest
  @CsvSource({
    "https://example.org/Zqx, https://example.org/Zqx, true",
    "https://example.org/Zqx, webcal://EXAMPLE.org/Zqx, true",
    "https://example.org?Zqx, webcals://example.org/?Zqx, true",
    "https://example.org/Zqx, https://example.org/zqx, false",
    "https://example.org/Zqx, https://example.org:8443/Zqx, false",
    "https://example.org/?Zqx, https://example.org/, false",
    "https://example.org/Zqx, http://example.org/Zqx, false"
  })
  void anAddressIsThereOnce(String first, String second, boolean same) {
    String text =
        row("url = \"" + first + "\"") + row("allow_http = true\nurl = \"" + second + "\"");
    if (same) {
      assertTold("line 5, column 7: calendar.subscription[1].url: " + TWICE, text);
    } else {
      assertEquals(List.of(), read(text).problems());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"red", "3366cc", "#36c", "#3366cg", "#3366cc00", ""})
  void aColorHasSixDigits(String color) {
    assertTold(
        "line 3, column 9: calendar.subscription[0].color: expected a colour such as #3366cc,"
            + " found the text \""
            + color
            + '"',
        row("url = \"https://example.org/Zqx\"\ncolor = \"" + color + "\""));
  }

  @ParameterizedTest
  @ValueSource(ints = {4, 10081})
  void theMinutesHaveTheirLimits(int minutes) {
    String url = "url = \"https://example.org/Zqx\"\n";
    assertTold(
        "line 3, column 19: calendar.subscription[0].refresh_minutes: expected a whole number from"
            + " 5 to 10080, found "
            + minutes,
        row(url + "refresh_minutes = " + minutes));
    assertEquals(List.of(), read(row(url + "refresh_minutes = 5")).problems());
    assertEquals(List.of(), read(row(url + "refresh_minutes = 10080")).problems());
  }

  @Test
  void aRowHasAnAddress() {
    assertTold(
        "line 1, column 1: calendar.subscription[0].url: missing, " + WHOLE, row("name = \"A\""));
    assertTold(
        "line 2, column 7: calendar.subscription[0].url: " + WHOLE + ", found 1", row("url = 1"));
  }

  /** An address that stands in the place of another value is not repeated either. */
  @Test
  void anAddressInAWrongPlaceIsNotRepeated() {
    String address = "\"https://example.org/Zqx\"";
    assertTold(
        "line 1, column 17: calendar.ics[0]: expected a file or a folder of this computer, not an"
            + " address, found an address",
        "calendar.ics = [" + address + "]\n");
    String row = row("url = \"https://example.org/\"");
    assertTold(
        "line 3, column 9: calendar.subscription[0].color: expected a colour such as #3366cc,"
            + " found an address",
        row + "color = " + address + "\n");
    assertTold(
        "line 3, column 14: calendar.subscription[0].allow_http: expected true or false, found an"
            + " address",
        row + "allow_http = " + address + "\n");
    for (String wrong :
        List.of("url = https://example.org/Zqx\n", "url = \"https://example.org/Zqx\n")) {
      List<PreferenceProblem> told = read(row(wrong)).errors();
      assertFalse(told.isEmpty());
      assertFalse(told.toString().contains(SECRET), "the address is a secret");
    }
  }

  @Test
  void theModelDoesNotSayTheAddress() {
    PreferencesResult read =
        read(row("url = \"https://example.org/Zqx\"\nname = \"Zqx\"\ncolor = \"#3366cc\""));
    assertEquals(1, read.preferences().calendar().subscriptions().size());
    assertFalse(read.preferences().toString().contains(SECRET));
    assertTrue(read.preferences().toString().contains("refreshMinutes=60"));
  }
}
