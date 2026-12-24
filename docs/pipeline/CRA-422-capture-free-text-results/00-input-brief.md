# Input Brief: CRA-422 — Capture free-text results from a hearing (backend)

> **Stage 0 — Input brief** · Service: `service-cp-crime-hearing-results-unstructured-drafts`
> **Jira: [CRA-422](https://hmcts.atlassian.net/browse/CRA-422)** (CPR-02) · Programme: CRA-216
> Branch: `docs/CRA-422-DOCS`

## Ask
Design the backend for CRA-422: build the first two operations of the contract so the Send to
admin tab can load and save a draft.

1. **Workflow 1, load the tab:** `GET /hearings/{hearingId}/{hearingDay}/submission`
   (`getSubmission`). On a day with nothing saved it returns `NOT_STARTED` and an empty draft
   (ETag `"0"`), never 404.
2. **Workflow 2, save the draft:** `PUT /hearings/{hearingId}/{hearingDay}/submission/draft`
   (`saveDraft`). The UI sends the whole draft tree with `If-Match`. The first save creates the
   submission. The response is the full state with the new ETag.
3. **Round trip:** after a save, `getSubmission` returns exactly the draft that was saved,
   filtered against the hearing as it is now.

The docs come first: requirements, design, Jira sub-tickets and test specs. Code follows after review.

## Sources
| Source | Where |
|---|---|
| Story and acceptance criteria | CRA-422, verbatim below |
| Design (authoritative) | Confluence "CRA-CPR Tool Replacement – Low-Level Design" (export of 23 Dec 2026): §2 data model, §3.1–3.4 API, conventions, state and errors, §4.1 workflow 1, §4.2 workflow 2, §4.9 access, §5 integrations, §8 non-functional, §10 open points |
| REST contract | `api-cp-crime-hearing-results-unstructured-drafts` 0.0.3, `openapi/openapi-spec.yml`: `getSubmission`, `saveDraft`, schemas `SubmissionState`, `Draft`, `DraftContent`, `Result*`, `Rules`, `RulesProblem`, `ConflictProblem` |
| Pattern reference | CDKS, `cp-case-document-knowledge-service`: controller → service → repository layering, JPA domain entities, mappers, CQRS clients (`clients/hearing`), `GlobalExceptionHandler`, task manager use, test layout |
| This service today | Stub `SubmissionController` (501), `ActionRoute`, Drools rules, `V1001__submission_and_submission_email.sql`, WireMock usersgroups stubs |

## Scope: backend
- `SubmissionController.getSubmission` and `SubmissionController.saveDraft`, with their service, persistence, hearing client, validation, error handling and tests.
- The check of the draft against the hearing (`hearing.get.hearing`, LLD §4.2) on every load and save, called as the user.
- Reason for use check on save (reference data `unstructured-draft-reasons`, LLD §5.1, change 2), called as the system user.
- Optimistic locking: `If-Match` against `row_version`; 428 when the header is missing, 409 `DRAFT_CHANGED` when it is stale; the one-draft index for concurrent first saves.
- Problem details (RFC 9457) with the contract's codes for these two operations.

## Out of scope (other tickets)
- Submit (`submitVersion`, workflow 3), discard (`discardDraftChanges`, Cancel while updating), version history, send status, email, outbox and task manager. Neither operation here queues work.
- The UI: tab, defendant selection, the Defendants panel, the confirmation banner text, and the user's name in "Saved by" (the API returns only the user ID).
- Change labels and comparison with earlier versions (LLD §4.3: not decided, do not build).

## Acceptance criteria mapped to the backend
| AC | Backend responsibility |
|---|---|
| AC1 (M1) | Magistrates' only: first save refuses a non-Magistrates' hearing (422 `NOT_MAGISTRATES_HEARING`). State drives the UI: `NOT_STARTED` (defendant selection), `DRAFT` (entry screen), `SUBMITTED` (history) |
| AC2 (M2) | URNs and names are taken from hearing, not trusted from the client; IDs checked against hearing; items no longer in the hearing left out (load) or removed (save); array order kept as sent |
| AC3, AC7 | One `text` per offence, application and cloned offence, stored in the tree; 10,000-character limit (422 `TEXT_TOO_LONG`) |
| AC5 (M52) | Submission is per hearing and sitting day; a new hearing or day starts `NOT_STARTED`; nothing carried over |
| AC6 | Save keeps selection, text, reason, priority and announced time; nothing sent; response gives `updatedBy` and `updatedAt` for the confirmation |
| AC8, AC10 | Tree rules: each case has at least one selected defendant, a selected defendant has offences, an unselected one has none (400). Defendants can be added or removed on any save. Applications whose linked cases or subject defendant are not selected are removed |
| AC9 | UI only |

## Fixed decisions (do not reopen)
- **Data model:** `V1001__submission_and_submission_email.sql` is on `main`. Any change is a new `V1002__…` migration and needs explicit agreement. `announced_time` is `TIME`, agreed with the architects.
- **Contract 0.0.3** is the source of truth. Implement the generated `SubmissionApi`; never hand-write the signature.
- **CDKS** is the standard for layering, naming, mappers, clients, exception handling and tests.
- Store users by ID only. Never log result text, names, URNs or email addresses.

## Appendix: CRA-422 as written (verbatim)

**CPR-02 Capture free-text results from a hearing**
As a legal adviser or court associate, I want to open a CPR page from a Magistrates' Court hearing and type the result for each offence and application, so that admin can enter the results without me completing the Excel CPR form.
Covers M1, M2, M3, M4, M5, M5A.

**AC1: The Send to admin tab opens from a Magistrates' Court hearing only (M1)**
GIVEN I am a legal adviser or court associate with the permission
WHEN I view a hearing in the Magistrates' Court and select the Send to admin tab
THEN where nothing has been saved or submitted for the hearing and date of hearing, the defendant selection page opens (AC8)
AND where an entry has been saved but not submitted, the entry screen opens with what I saved (AC6)
AND where an entry has been submitted, Submission history is shown (CPR-06)
AND the Send to admin tab is not shown on a hearing that is not in the Magistrates' Court

**AC2: Case, defendant, offence and application details come from Common Platform (M2)**
GIVEN I have selected one or more defendants (AC8)
WHEN the entry screen loads
THEN it shows the case, defendant, offence and application details Common Platform already holds, for every defendant I selected and every one of their offences and applications on the cases I selected them for
AND every application in the hearing for a defendant and case I selected is shown, whatever its type, not only the active order breach applications in AC7
AND defendants I did not select, and their offences and applications, are not shown
AND the details are read-only and I am not asked to type or re-key any of them
AND the offence details show the offence numbering, as it is shown in Manage Hearings, including the offence numbering on any cloned offences which are part of an application
AND in the "All defendants" view (AC9) the cases, defendants, offences, applications and cloned offences are shown in exactly the same order as on the Enter results screen for the hearing
AND the order cannot be changed on the Send to admin tab, and is the same whether or not text has been entered

**AC3: Each offence and each application has its own free-text box that can be edited before submitting (M3, M4, M5)**
GIVEN the capture page is open
WHEN I view the offences and applications
THEN each offence and each application has its own box, shown with that offence or application, in which I can type the result as free text
AND text typed against one offence or application is held separately from the others, so admin can see which result belongs to which offence or application
AND until I submit, I can read, change or remove the text in any box
AND I can copy text from one box and paste it into another, then edit it there

**AC5: A later hearing starts a new submission (M52)**
GIVEN an entry was submitted for a case at a previous hearing
WHEN I open the Send to admin tab for that case at a future hearing
THEN the defendant selection page opens with no defendants selected, unless there is only one case in the hearing with only one defendant, who is automatically selected (AC8)
AND no free text, priority, time or selection is carried over from the previous hearing
AND no previous submissions are shown for this hearing, and I am not offered the previous hearing's entry to update
AND submitting creates a new submission for this hearing, starting at version 1
AND the previous hearing's submissions stay in the Submission history of that hearing (CPR-06), and are not shown for this hearing

**AC6: An entry that has not been submitted is kept and can be seen and edited**
GIVEN I have selected defendants and started to enter text in the Send to admin tab for a hearing and I have not submitted it
WHEN I select "Save draft results", navigate away from the tab and later navigate back to it for the same hearing
THEN everything I entered is still there: the defendants and cases I selected, the text against each offence and application, the priority and the time the court announced the result for each defendant
AND nothing is sent to admin until the entry is submitted
AND when I select "Save draft results", a confirmation message is shown: "Entry saved. It has not been sent to admin. Saved by [user's name], [date], [time]." For example: "Entry saved. It has not been sent to admin. Saved by A. Legal-Adviser, 19 Nov 2026, 11:20."
AND "Save draft results" is the first button and "Submit hearing results" the second (CPR-04 AC7)

**AC7: An active order breach application and its cloned offences added in Manage Hearings are shown with their own free-text boxes**
GIVEN a user has added an active order "commission of further offence" breach to the hearing in Manage Hearings, using the active order check box and the application type ahead
WHEN I open the Send to admin tab for that hearing
THEN the application and the offences cloned for it are shown in the Send to admin tab, as well as the case, defendant and offence details in AC2
AND there is a free-text box below the application and below each cloned offence, in which I can type the result
AND these boxes behave in the same way as the offence and application boxes in AC3: text typed in one is held separately from the others, and until I submit I can read, change, remove, copy and paste the text
AND the application and cloned offence details are read-only and I am not asked to type or re-key any of them
AND the cloned offences show the offence numbering, as it is shown in Manage Hearings
AND the application and its cloned offences are shown in the same position and order as on the Enter results screen for the hearing (AC2)

**AC8: Defendants are selected when the tab is first opened, after the reason for use, and at least one must be selected to continue**
GIVEN nothing has been saved or submitted for the hearing and date of hearing, and I have opened the Send to admin tab and selected a reason for use on the first screen (CPR-12 AC1)
WHEN I select "Continue" on the reason for use screen
THEN a page is shown with the heading "Which defendants are you entering results for?" and the text "Select all that apply." and "Any defendants you do not enter results for now will need their results entered separately."
AND every case in the hearing is listed, in the same order as on the Enter results screen, showing its URN and its number of defendants, for example "SJ284386959 3 defendants"
AND under each case there is a checkbox for each defendant on that case, and no checkbox is ticked, except where there is only one case in the hearing with only one defendant on that case
AND where there is only one case in the hearing and only one defendant on that case, that defendant is automatically selected: their checkbox, and "Select all defendants in this hearing", are already ticked when I arrive on the page, and I can untick them
AND a defendant who is on more than one case in the hearing has a checkbox under each of those cases, so I can select them for some cases and not others
AND a "Select all defendants in this hearing" checkbox is shown above the first case; ticking it ticks every defendant on every case in the hearing, unticking it unticks them all, and it becomes unticked when I untick any one defendant
AND when I select "Continue" with at least one defendant ticked, the entry screen opens for the defendants I selected
AND at least one defendant must be ticked before I can continue to the entry screen
AND when I select "Continue" with no defendant ticked on any case, I stay on the page and the entry screen does not open
AND an error summary with the heading "There is a problem" is shown at the top of the page, with the error "Select at least one defendant" as a link that takes me to the first defendant checkbox
AND the same error message, "Select at least one defendant", is shown above the list of cases and defendants
AND anything I have already done on the page is kept
AND the error is cleared when I tick a defendant and select "Continue"

**AC9: The Defendants panel shows one defendant's offences and applications or all defendants**
GIVEN I am on the entry screen
WHEN I view the Defendants panel
THEN it has the heading "Defendants (n)", where n is the number of different defendants in the entry
AND it lists "All defendants" first, then each selected defendant once, even where they are on more than one case, each with the number of cases they are included on, for example "2 cases"
AND when I select a defendant's name, a details box shows their name, address, date of birth and status before hearing, read only, and only that defendant's offences, applications and cloned offences are shown, grouped by case
AND when I select "All defendants", every selected defendant's offences, applications and cloned offences are shown in one view, in the same order as on the Enter results screen (AC2)
AND the selected item is shown as selected in the panel, and the page states which view I am in, for example "Showing Savanna ZIEMANN only" with a "Show all defendants" link
AND text I have entered is kept when I switch between defendants and "All defendants"
AND the priority and the "Save draft results" and "Submit hearing results" buttons are shown in every view and apply to the whole entry, not only to the defendant shown
AND after I first select defendants, the entry screen opens showing the first defendant in the list

**AC10: Defendants can be added or removed at any time, before or after submission**
GIVEN I am on the entry screen, either before I have submitted or when I am updating an entry that has been submitted (CPR-07 AC1)
WHEN I select "Change defendants" in the Defendants panel
THEN the defendant selection page (AC8) opens with my current selection ticked
AND I can tick or untick any defendant on any case in the hearing (CPR-03)
AND when I select "Continue", the entry screen shows the offences and applications for the new selection, and text entered against defendants who are still selected is kept
AND when I select "Cancel" or "Back to Send to admin", I return to the entry screen and my selection is unchanged
AND if I untick a defendant I have entered text against, I am warned before the text is discarded (CPR-03 AC4)
AND at least one defendant must stay selected: if I select "Continue" with no defendant ticked, the error in AC8 is shown and I stay on the selection page
AND before submission, defendants I add or remove are not recorded as changes: the first version sent to admin contains the defendants selected when I submit
AND after submission, defendants I add or remove are sent to admin as the next version when I resubmit (CPR-07 AC7)
AND the same information is shown in the UI when the submissions are viewed: Submission history shows a summary of the defendants added or removed against that version (CPR-06 AC2), and the view of the version lists each one, labelled "Added" or "Removed" (CPR-06 AC4)
