# The keys of M14 and their tests

For the exit criterion of `M14.md`: every key of `CONFIG.md` §16 has its field, its
explanation in both languages and a behavioural test of each value. Checked in M14-T20.

## What holds for every key

- **The field.** `CatalogTest.everyKeyOfTheConfigurationIsListed` fails if a key has no
  field. `PreferencesWindowTest.whatIsEnteredHereSaysTheSameAsWhatIsWrittenByHand` enters a
  value in the field of every key and compares it with the file written by hand.
- **The explanation.** `ExplainedSettingsTest`, both languages: `everyFieldHasATitle`,
  `everyFieldHasAnExplanation`, `everyTitleIsTranslated`, `everyExplanationIsTranslated`.
- **What is read, and the errors.** `PreferencesReaderTest`, `PreferencesValidationTest`.
- **The reference.** `docs/configuration.md` is written by hand;
  `DocumentedPreferencesTest` compares its keys and defaults with those that are read, and
  reads its examples and those of `docs/emacs.md`. `PreferencesReaderTest.sampleIsRead`
  reads `examples/preferences.toml` without a problem.

The fields are in the Preferences window: `NotesPages.journal()` (page Journal) where the
table says Journal, `NotesPages` (page of the notes of a period) where it says Notes,
`AgendaPages` where it says Agenda.

## The values

The tests named here are about behaviour. "New" marks those that M14-T20 added, for a value
that had none.

| Key | Value | Field | Test |
|---|---|---|---|
| `ui.journal.parts` | The default, all eight | Journal | `DayJournalTest.thePartOfEachKind`, `.theDayOfEverything`; `JournalColumnTest.theHeadSaysTheDayAndEachPartItsNameAndItsCount` |
| | The order | | `DayJournalTest.anEntryStandsInTheFirstPartThatTakesIt` |
| | Each of the eight left out | | New: `DayJournalTest.aPartThatIsNotNamedIsNotThere` |
| | The name of a section | | `JournalColumnTest.theHeadSaysTheDayAndEachPartItsNameAndItsCount`; `PreferencesWindowTest.thePartsOfTheDayFollowThoseOfTheUser` |
| `ui.journal.under_way` | A query | Journal | `DayJournalTest.theQueryOfWhatIsUnderWay`, `.aQueryThatCannotBeEvaluatedIsTold` |
| | `""` | | New: `DayJournalTest.withoutAQueryNoKeywordIsUnderWay` |
| `ui.journal.scheduled_before_deadline` | `"under-way"` | Journal | New for the word written out: `DayJournalTest.anEntryBetweenItsDatesIsWhereThePreferencesPutIt` |
| | `"late"` | | The same |
| `ui.journal.done` | `"closed"` | Journal | New alone: `DayJournalTest.doneListsWhatIsAskedFor` |
| | `"clock"`, `"state"`, `"note"` | | `DayJournalTest.doneListsWhatIsAskedFor`, `.aLineOfDoneIsInNoOtherPart` |
| | `[]` | | `DayJournalTest.doneIsNotThereWithoutARecord` |
| `ui.journal.linked` | `"links"`, `"dates"`, `"mentions"` | Journal | `DayLinksTest.thePreferencesChooseTheLists`; `UnderNoteTest.bothListsSayTheirKindsTheirPagesAndTheLines` |
| | `[]` | | `UnderNoteTest.eachListCanBeTurnedOffAlone` |
| `ui.journal.on_this_day` | `true` | Journal | `OnThisDayTest.theLastYearIsFirst`; `UnderNoteTest.bothListsSayTheirKindsTheirPagesAndTheLines` |
| | `false` | | `OnThisDayTest.thePreferencesMayWantNone`; `UnderNoteTest.eachListCanBeTurnedOffAlone` |
| `ui.journal.stream_order` | `"newest-first"` | Journal | `JournalAllTest.everyDayWithANoteIsShownWithItsDateItsCountAndItsNote`, `.theDaysOfAPeriodAreShownOnTheirOwn` |
| | `"oldest-first"` | | `JournalAllTest.theOldestDayComesFirstIfThePreferencesWantIt`, `.theDaysOfAPeriodAreShownOnTheirOwn` |
| `ui.journal.section[].name`, `.query` | Texts | Journal | `DayJournalTest.aSectionIsOnTheDaysThatItSays`; `JournalColumnTest.theHeadSaysTheDayAndEachPartItsNameAndItsCount` |
| `ui.journal.section[].on` | `"today"`, `"every-day"` | Journal | `DayJournalTest.aSectionIsOnTheDaysThatItSays` |
| `notes.daily.carry_over` | `"offer"` | Journal | `JournalEarlierTest.onlyTodayHasThePart`, `.theTasksGoToTheNoteInSightAndOneUndoBringsAllBack` |
| | `"off"` | | `JournalEarlierTest.withoutTheOfferThereIsNoPartAndNoCommand`. On the command line it changes nothing (new): `CarryOverCommandTest.theCommandIsRunEvenIfTheOfferIsOff` |
| `notes.daily.carry_over_days` | A number | Journal | `JournalEarlierTest.aNoteOlderThanTheDaysThatCountIsLeftAlone`; `EarlierNotesTest.theDaysAreThoseBeforeToday` |
| | `1`, the default `30`, `3660`: the first day that counts | | New: `EarlierNotesTest.theFirstDayThatCounts` |
| `notes.daily.properties` | Names, in their order | Journal | `JournalPropertiesTest.theLineHasEachNameWithItsValueOrADash`, `.theNamesAreThoseOfThePreferences` |
| | `[]` | | `JournalPropertiesTest.nothingIsShownWithoutNamesOrNotes` |
| `agenda.inactive_timestamps` | `true`, `false` | Agenda | `DayJournalTest.anInactiveTimestampIsWhereAnActiveOneIs`; `TimeGridRequestTest.inactiveDatesAreThereWhenThePreferencesWantThem`; the oracle cases `agenda/inactive-*` |

## The new placeholders

| Placeholder | Where | Test |
|---|---|---|
| `{EEEE}`, `{MMMM}`, `{d}` | `notes.daily.template` | `NoteWriterTest.theNamesOfTheDayAndTheMonthAreThoseThatAreGiven`; `DayNotePageTest.theNamesOfTheTemplateAreInOfTheWindow` (both languages) |
| | `notes.daily.entry` | New, both languages: `JournalNoteTest.anEntryNamesItsDayInTheLanguageOfTheWindow` |
| | The templates of the week, the month and the year | `NoteWriterTest.theNamesOfTheDayAndTheMonthAreThoseThatAreGiven`; new for the month and the year |
| `{ww}`, `{xxxx}` | The same places | The same tests; new for the month, the year and the entry |
| All | Refused in a `file_name`, as `CONFIG.md` says | `PreferencesValidationTest` |

## The other layouts

`JournalLayoutTest.theOtherLayoutsHaveNothingOfTheJournalOfADay` (new), for `panes`, `focus`,
`planner` and `strip`: the page of the day is `DayNotePage`, nothing of the Journal page is in
the window, its commands are disabled with their reason, and the image of the page is the same
bytes whatever the keys of §16 say.
