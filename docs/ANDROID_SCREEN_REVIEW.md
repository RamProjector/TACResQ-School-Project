# Android screen review

Last updated: 2026-11-17

This register tracks visible UI findings from source review. A change is not considered device-verified until it has been exercised on supported Android layouts.

## Implemented on PR #334

### Requester
- The adaptive request/response history pane previously treated an empty list as “Nothing here yet” even when the ViewModel had retained no live records because refresh failed, or when only cached requester statuses were available. It now distinguishes loading, confirmed empty, and stale/unavailable states, warns in both list and detail panes when the last-loaded snapshot is not current, and provides an explicit refresh action from either pane.
- When live request refresh failed, the UI could still render “No requests yet” because the failed state intentionally clears live incidents and exposes cached statuses separately. The empty state and section heading now appear only after a successful live status check (or during initial loading); cached/unknown states no longer masquerade as a confirmed empty list.

- Dispatcher summary metrics previously labelled the incident total only as “Total”, the available-unit count only as “Available”, and the panel “Live overview” even when the retained snapshot could be stale. Renamed these to “Incidents”, “Ready units”, and “Dispatch overview” so each count has a clear subject and the heading does not imply guaranteed live freshness.

- Pending dispatcher cards presented “Select response team” and the claimability toggle as two equally prominent outlined buttons, competing for attention. Kept team selection as the primary outlined action and demoted the reversible field-claiming toggle to a full-width text action; both remain gated by the same busy/freshness checks.

- Pending-queue waiting age was colored as an error after an undocumented 15-minute threshold. Removed that arbitrary escalation cue; elapsed time remains visible and the queue remains oldest-first. A red urgency threshold should be introduced only when an approved dispatch/SLA policy defines it.

### Responder active responses
- The same routing-provider and fallback explanation appeared inside every active incident card with valid coordinates. Consolidated it into one note beneath the active-response heading whenever at least one active incident has a valid pin; individual cards retain their route-preview action and missing-pin warning.

### Requester emergency form
- Emergency-type options already communicate selection through the radio control and selected-card styling. Removed the additional “Selected” text label repeated on the active option; the selectable row continues to expose its selected state to accessibility services.

### Responder and dispatcher
- The adaptive history pane now distinguishes initial loading from a confirmed empty list and marks retained last-loaded records as potentially stale when refresh fails.
- Shared team-status guidance was repeated inside each active responder/dispatcher incident card. Moved it to the section heading.
- Arrival-versus-GPS-sharing guidance repeated in each en-route responder card. It now appears once when an en-route response exists.
- The no-available-unit message repeated on every pending dispatcher incident. It now appears once above the queue; assignment actions remain gated on available units.
- Dispatcher refresh failures retain the last loaded incident/unit snapshot. The warning now explicitly labels those lists as potentially out of date, and the empty active-queue message no longer claims there are currently no active incidents when sync has failed. The separate “Assignment paused” card duplicated the shared sync warning, so its operational consequence is now appended to the same sync panel; the existing Refresh action remains the single recovery affordance.

### Authentication
- The password-reset UI claimed a reset link had been sent, but the repository method only validated the email and returned success; no auth recovery request existed. Replaced the fake send flow with a clear unavailable-state message and removed the unused success-returning stub.

### Profile
- Name, email, and role were repeated in both the identity header and the account-details list. Removed the duplicate rows while retaining the optional mobile number.
- Step-Up Security / OTP was a local-only switch with no verification backend or security effect. Removed it rather than implying that sensitive operations were protected.
- Account deletion confirmation claimed a request was submitted, but its callback only changed a local message. Replaced the false success path with an explicit information dialog stating that in-app submission is not connected.
- Location-sharing copy incorrectly implied sharing only occurred while the app was open. Updated it to reflect the responder screen's documented background-sharing behavior for an active en-route response with sharing enabled.

### Messages and notifications
- The chat header repeated its incident context in both title and subtitle and consumed additional space with a persistent reminder card. Kept the incident identifier and replaced the subtitle with the access-scope reminder; removed the extra card.
- Notification header copy was redundant with the push-optional explanation in the status card. The header now names the content of the screen, leaving the practical push/inbox guidance in one place.

### Incident chat
- Incoming messages were merged into the conversation during polling, but the list only scrolled to the bottom once on initial load. It now follows newly received messages only when the reader is already near the bottom; reading older messages no longer gets interrupted by incoming updates.
- The composer is disabled while a saved pending message is being restored, preventing an editable-looking input during the integrity/recovery check.
- The character counter is hidden during ordinary typing and appears near the 2,000-character limit to reduce persistent composer clutter.

### Notifications
- A forced inbox refresh could supersede an earlier request, but the earlier request's success/failure callbacks did not check the refresh generation. If cancellation was not observed promptly by the underlying call, an older response could overwrite the newer inbox snapshot. Success, failure, and exception publication now require the current generation.
- The inbox already exposes a Refresh action in its status panel; the empty-error card also showed a second Try again button for the same operation. Removed the duplicate action so there is one consistent refresh affordance.

## Follow-up review required
- Implement password recovery through a real Supabase Auth recovery endpoint, including redirect/deep-link handling and a confirmation/error state, before restoring an email-send action.
- Implement a real account-deletion request workflow only after the authorized operator, request destination, identity verification, audit requirements, retention exceptions, and server-side state transition are defined. Do not restore a success state without a confirmed backend response.
- Add step-up verification only when a real server-enforced challenge flow exists; a local preference is not a security control.
- Review privacy-notice statements about controller identity, retention, lawful basis, encryption, and contact channels with the responsible organization before treating the notice as legally approved.
- Verify Profile, chat, and notification layouts on compact phones, landscape, split-screen, and expanded windows.
- Manually validate chat participant visibility, message sending, image upload/download failure states, notification deep links, and account sign-out behavior.

## Validation boundary
- Changes are source-reviewed only. No Gradle build, unit tests, emulator, physical-device, backend, or legal review was performed for this screen pass.


## Dispatcher field-unit scan order — 2026-11-17

- **Finding:** The field-unit section was labelled “Current availability” but rendered units in repository/API order. Dispatchers had to scan the entire list to find available responders/drivers, even though available units are the immediately actionable group.
- **Change:** Stable-sort the displayed field-unit list so units with `AVAILABLE` duty status appear first. All other units remain visible in their existing relative order; unknown/off-duty/assigned/in-progress states are not collapsed or reclassified.
- **Safety boundary:** This is presentation-only. The assignment dialog and its fresh-data guard continue to derive eligibility from the existing `availableUnits` filter; the display sort does not grant eligibility or alter backend ordering/state.
- **Validation:** No build, tests, emulator, or device checks run.


## Responder requester-contact hierarchy — 2026-11-17

- **Finding:** Active-response cards concatenated the requester's name and phone number into one comma-separated string prefixed by “Requester:”. This made two different pieces of operational contact information harder to scan and gave no clear field hierarchy.
- **Change:** Present a “Requester contact” label, then the available name and phone number on separate lines. Missing name/phone values are omitted independently; the remaining contact detail stays visible.
- **Privacy/operations boundary:** Did not hide or remove the phone number. It remains directly available to the assigned responder because contact may be operationally necessary. No dialer, clipboard, authorization, data-fetch, or backend behavior was added or changed. Existing assigned-incident scope remains the access boundary.
- **Validation:** No build, tests, emulator, or device checks run.


## Responder duty-status controls — 2026-11-17

- **Finding:** The selected duty-status FilterChip remained enabled. Tapping the already-selected “Available” or “Off duty” option could submit the same status again, creating an unnecessary repository request and refresh with no visible state change.
- **Change:** Disable each chip when it already represents the current status, while retaining the existing busy guard. The alternative status remains selectable only when the screen's existing assignment/freshness checks allow duty changes.
- **Safety:** No duty-state rules, active-assignment restrictions, backend behavior, or status mapping changed. The UI only avoids submitting a no-op selection.
- **Validation:** Source review only. No build, tests, emulator, or device checks run.


## Responder location-sharing status clarity — 2026-11-17

- **Finding:** The tracking controller publishes informational messages as well as failures (including “Starting location sharing…” and the normal “Sharing approximate location…” message). The screen treated every non-null message as “Needs attention”, even while a session was starting successfully. It also applied one tracking message to every en-route incident card, including cards unrelated to the active sharing session.
- **Change:** Track the controller's explicit starting state, show “Starting” until the first confirmed location send, reserve “Needs attention” for messages after a confirmed send, and scope the card's message/attention styling to the incident whose ID is actually being tracked. Direct start/resume verification failures are also surfaced through the existing screen error banner so they are not silently lost when no session is active.
- **Safety:** No location collection, permission, service, assignment verification, or sharing lifecycle behavior changed. The change only corrects status presentation and surfaces existing failure results.
- **Validation:** Source review only. No build, tests, emulator, or device checks run.


## Dispatcher active-team progress density — 2026-11-17

- **Finding:** The active-team summary showed both “N of M responders have started their response” and “K still marked Assigned”. The second line repeated the exact complement of the first, while “started” was less precise than the actual rule being counted (any individual status other than ASSIGNED).
- **Change:** Use one concise, source-accurate line: “N of M responders moved beyond Assigned”. Remove the redundant complement line. Expanded member details and individual status pills remain available.
- **Safety:** Counts still derive from the same assigned-user status list and the same status-not-ASSIGNED predicate. No team assignment, aggregate incident status, status transition, or backend behavior changed.
- **Validation:** Source review only. No build, tests, emulator, or device checks run.


## Dispatcher field-unit contact readability — 2026-11-17

- **Finding:** Field-unit cards concatenated role and phone into one unlabeled line (`Role · number`). This made a personal contact number look like part of the role metadata and gave role/contact no visual hierarchy.
- **Change:** Keep role as its own secondary line and show a nonblank phone number separately with an explicit “Contact:” label. Missing or blank phone values remain omitted.
- **Safety:** The same dispatcher-only unit data is used; no new contact lookup, exposure, dialer action, permission, or backend behavior was added. Existing phone visibility for dispatchers is preserved.
- **Validation:** Source review only. No build, tests, emulator, or device checks run.


## Dispatcher overview metric relevance — 2026-11-17

- **Finding:** The overview counted every incident returned by the dispatch queue as “Incidents”, while the actionable queue below separates only Pending and Active incidents. That total can include completed/cancelled records and is not a useful immediate dispatch metric; it also consumed a full extra metric cell and made the overview taller.
- **Change:** Remove the ambiguous all-record count. Keep the three operationally useful counts—Pending, Active, and Ready units—in one compact row. The counts continue to use the same pending/active filters and the same available-duty filter used by the corresponding sections/actions.
- **Safety:** No incidents are hidden or filtered differently; only the overview metric was removed. Queue contents, assignment eligibility, duty status, and backend calls are unchanged.
- **Validation:** Source review only. No build, tests, emulator, or device checks run.


## Dispatcher pending queue unconfirmed empty state — 2026-11-17

- **Finding:** When a refresh failed but the retained incident snapshot contained no pending records, the empty state could still say “No pending incidents.” The previous failure wording only appeared when the entire incident list was empty, not when a stale non-empty snapshot had no pending subset.
- **Change:** The pending empty state now distinguishes an unconfirmed last-loaded snapshot, an in-progress check, and a successfully refreshed empty queue. A failed refresh explicitly says the current status is unconfirmed regardless of whether other cached incidents exist.
- **Safety:** No cached records are cleared or reclassified. Assignment freshness gates, queue filters, ordering, and backend calls remain unchanged.
- **Validation:** Source review only. No build, tests, emulator, or device checks run.


## Dispatcher field-unit snapshot freshness — 2026-11-17

- **Finding:** The dispatcher retained the last successful field-unit list when a refresh failed or was in progress. Although assignment actions were paused, the Field units subtitle still said “Current availability,” the Ready units metric looked current, and the pending-queue helper could state that nobody was available as a present fact.
- **Change:** The field-unit section now labels retained records as “Last loaded availability · unconfirmed” whenever assignment data is not fresh. The overview metric changes to “Ready*” with an explanatory note. The no-available-units helper distinguishes a confirmed empty availability result from an unconfirmed cached snapshot.
- **Safety:** Cached records remain visible for continuity. No unit statuses, sorting, assignment eligibility, refresh behavior, or backend calls changed. Existing assignment freshness guards remain authoritative.
- **Validation:** Source review only. No build, tests, emulator, or device checks run.


## Dispatcher incident-list freshness — 2026-11-17

- **Finding:** Cached pending and active incident cards remain visible while a refresh is running or after a failed refresh. The global sync row explains the issue, but each queue section still presents its ordinary subtitle, making the cached list easy to mistake for a current snapshot during a quick scan.
- **Fix:** Pending and active section subtitles now switch to “Last loaded queue · unconfirmed” whenever the incident/unit assignment snapshot is not fresh. The normal oldest-first and team-progress descriptions return after a successful incident/unit refresh.
- **Scope:** Display-only. Cached records remain visible; queue filtering, sorting, incident visibility, assignment eligibility, and dispatch actions are unchanged.
- **Validation:** Source inspection only. No build, automated tests, emulator, or device validation performed.


## Dispatcher team progress completeness — 2026-11-17

- **Finding:** Team progress used the number of returned per-member status rows as its denominator. If `assigned_user_statuses` omitted one or more assigned members, the UI could present a smaller team as though it were the full response team; unrelated status rows could also inflate the count.
- **Fix:** Progress is now calculated only from distinct status rows whose user IDs belong to the incident's assigned team. The denominator uses the assigned team IDs, and missing status rows are explicitly reported as unavailable. When no matching status rows exist, the UI says individual updates are unavailable instead of hiding that limitation.
- **Scope:** Display-only. No assignment roster, status transition, backend query, or dispatch behavior changed.
- **Validation:** Source inspection only. No build, automated tests, emulator, or device validation performed.

## Dispatcher card hierarchy and duplicate status cleanup — 2026-12-07

- **Finding:** Closed-history incidents displayed their current terminal status in the shared `IncidentCard` header and repeated the same status beside a second timestamp row. Pending cards also repeated the no-available-unit explanation already shown once above the queue, while review and conversation occupied separate full-width action rows.
- **Change:** Keep the single status pill in the shared incident-card header; remove the redundant closed-history status/timestamp row. Keep the section-level availability explanation as the single source of that guidance. Group Review and Conversation into one horizontal secondary-action row, retain the primary Respond action and Show location action, and keep field-claiming as its own contextual control.
- **Safety:** Presentation-only. Pending/active/closed filters, oldest-first ordering, multi-responder assignment, availability and freshness gates, field-claiming RPC, incident review/media loading, chat navigation, location navigation, and read-only closed-history behavior remain unchanged. No database or API changes.
- **Research basis:** Material Design 3 card guidance recommends a clear hierarchy, scannable content, and restrained related actions; Android accessibility guidance recommends preserving at least 48dp interactive targets. The grouped secondary controls retain 48dp minimum height.
- **Validation:** Updated `tools/test_dispatcher_active_incident_filter.py` to reject duplicate closed-status pills and per-card availability repetition, and to require the grouped secondary actions. Source contract update only; build/CI/device validation remains pending.


## Dispatcher field-unit presence display — 2026-12-07

- **Finding:** Each field-unit card showed both duty availability (for example, “Available”) and session presence (“Offline”), plus a separate last-seen timestamp. These are different operational dimensions, but presenting both as stacked badges makes the roster look contradictory and visually noisy.
- **Change:** Each field-unit card now shows one presence pill only: “Online” when the authenticated session heartbeat is fresh, otherwise “Offline”. Removed the separate duty-status badge and last-seen line from this compact roster card.
- **Safety:** Duty status remains intact in the data model and continues to gate assignment eligibility together with fresh online presence and active-assignment checks. This is a presentation-only change; no presence heartbeat, duty status, assignment policy, SQL, or RPC behavior changed. A missing/null presence value is displayed as Offline (fail-closed), matching the rule that only an explicitly online unit is eligible for assignment.
- **Validation:** Updated the responder session-presence source contract to require one presence label and to ensure duty status and last-seen metadata are not repeated inside the roster card. Automated CI/build validation remains pending.


## Dispatcher Field units destination — 2026-12-07

- **Finding:** The separate Field units destination used a large orange summary card (“2 unit profiles returned”) and displayed each unit's duty status (“Available”) without the session-presence state. This conflicts with the dispatcher queue roster, where the operator needs to distinguish a unit that is operationally available from one whose authenticated session is actually online.
- **Change:** Removed the oversized summary card and its raw profile count. Each unit card now shows one session-presence label only: “Online” for a fresh authenticated heartbeat, otherwise “Offline”. Role remains visible; optional contact detail remains available to dispatch.
- **Safety:** Duty status is not removed from the model or backend and remains a separate assignment eligibility requirement alongside fresh online presence and active-assignment checks. This destination is informational and does not make a unit assignable. No database, RPC, heartbeat, duty-status, or assignment behavior changed. Missing/null presence displays Offline (fail-closed).
- **Validation:** Extended the responder session-presence source contract to cover both dispatcher unit-list surfaces. Build, CI, emulator, and device validation remain pending.


## Dispatcher field-unit directory redesign and online-first filtering — 2026-12-07

- **Finding:** The field-unit destination used a large orange summary card (“2 unit profiles returned”) and displayed each unit's duty status (“Available”) without the session-presence state. This conflicts with the dispatcher queue roster, where the operator needs to distinguish a unit that is operationally available from one whose authenticated session is actually online.
- **Change:** Removed the oversized summary card and its raw profile count. The directory now sorts online sessions first by default, then sorts names alphabetically within each presence group. Added a filter icon with three choices: all units (online first), online only, and offline only. Unit cards are compact, show name, role, and one Online/Offline presence indicator, and no longer show duty status or last-seen metadata.
- **Safety:** Filtering is presentation-only. Missing/null presence is treated as Offline. Duty status, active-assignment checks, and fresh-presence requirements remain enforced by the dispatcher assignment selector and server-side RPCs; this directory does not grant assignment eligibility. No database, RPC, heartbeat, or assignment behavior changed.
- **Validation:** Added source-contract assertions for the default sort, filter choices, and icon control. Build, CI, emulator, and device validation remain pending.


## Dispatcher active-incident card redesign — 2026-12-07

- **Finding:** Active incident cards repeated their purpose through separate “Response team” and “Team progress” labels, placed multiple full-width progress buttons alongside a full-width assignment action, and gave Review, Location, Conversation, and Assignment history separate vertical rows. This made a single incident consume excessive screen height and obscured the next operational action.
- **Change:** Reorganized active incidents as a compact dispatch workspace. The team summary now uses one concise row and a single assigned-member count. Pending active records use one primary “Assign response team” action, disabled unless the queue/unit snapshot is fresh and eligible units exist. Assigned records use the next valid shared incident milestone as their primary action. Review, Location, and Chat are grouped into one secondary action row. Assignment history remains expandable. Team release and add-responder actions remain available under their existing status, capacity, and freshness rules.
- **Safety:** No incident lifecycle, team membership, assignment capacity, location validation, chat authorization, assignment history, RPC, or database behavior changed. The UI still uses the existing dispatcher-owned shared status transition and assignment APIs. Invalid/missing coordinates disable Location rather than inventing a fallback.
- **Validation:** Added a source-contract check for the compact active card structure and preservation of primary/secondary actions. CI/build and device validation remain pending.


## Dispatcher active-incident availability messaging cleanup — 2026-12-07

- **Finding:** The active incident card added a second availability explanation (“Assignment requires an eligible online, available field unit.”) even though the incident already carries its authoritative status pill (for example, “Waiting for dispatch”). This repeated the reason assignment could not proceed and added another visual element to an already dense card.
- **Change:** Removed the per-card availability warning row completely. Keep the existing incident status pill and response-team summary; do not add an unavailable status card, banner, or duplicate warning. The assignment action remains guarded by fresh queue/unit data and the existing eligible-unit filter.
- **Safety:** No assignment rules changed. The button remains disabled unless the dispatch snapshot is fresh, the screen is not busy, and at least one unit passes the existing eligibility filter. ViewModel and server-side validation remain authoritative.
- **Validation:** Extended the active-incident source contract to reject the removed warning and any unavailable-state card/message in this section. Build, CI, emulator, and physical-device verification remain pending.


## Dispatcher pending-incident card redesign — 2026-12-07

- **Finding:** Pending incident cards used two large horizontal action rows, an extra full-width claimability action, and a separate queue-level paragraph explaining that no units were available. Invalid location data also produced another explanatory paragraph. This duplicated state already represented by the incident status pill and made pending cards taller than necessary.
- **Change:** Rebuilt each pending card around a compact waiting-age line, one full-width Respond action, and a single secondary row for Review, Location, and Chat. Field claiming remains available as a compact trailing action that clearly offers “Allow field claiming” or “Disable field claiming” based on its current state. Removed the queue-level no-available-unit paragraph and the per-card invalid-location paragraph; the existing incident status pill remains the status indicator. The Location action is simply disabled when coordinates are missing or invalid.
- **Safety:** Respond is enabled only when the UI is not busy, the assignment snapshot is fresh, and at least one eligible online/available unassigned unit exists. Field-claiming mutations still require a fresh snapshot and are checked again by the ViewModel and backend. No incident status, team assignment, claimability, location, or authorization rules were changed.
- **Validation:** Added a source-contract test for pending card actions, eligibility gating, compact claimability state, and absence of redundant availability/location warning paragraphs. CI/build and physical-device verification remain pending.


## Dispatcher incident review redesign — 2026-12-07

- **Finding:** The review page presented incident identity, report, location, response team, and evidence as a long ungrouped text sequence. Large evidence images dominated the scroll, attachment metadata used verbose repeated labels, and the page did not visually distinguish the incident summary from supporting evidence.
- **Change:** Reorganized the page into a compact incident summary card with the authoritative shared status pill, separate bordered sections for emergency report, location, and response team, and one evidence workspace with photo/video counts. Evidence items now use concise Photo/Video labels, compact metadata, bounded 150–230 dp image previews with crop, and an explicit full-photo action. Video playback remains an explicit action. The full-screen zoom/swipe image viewer and full-screen video playback remain intact.
- **Loading and failure behavior:** Preserved sequential attachment loading, per-item download progress and errors, retrying failed media, attachment-list retry, temporary video-file cleanup, and the existing private attachment download callback. Missing coordinates remain non-navigable; no default location is substituted.
- **Safety:** No incident fields, lifecycle transitions, assignment permissions, media storage paths, download authorization, MIME/size metadata, or backend RPC behavior changed. The review page remains read-only.
- **Validation:** Added source-contract assertions for the summary/status, distinct sections, bounded evidence preview, full-screen viewer entry, attachment retry, and existing authorized download path. CI/Android build and device layout verification remain pending.


## Android video thumbnail consistency — 2026-12-07

- **Root cause:** The dispatcher incident review downloaded videos to temporary cache files and exposed only a playback button; no frame extraction or thumbnail rendering existed. Requester edit preview and responder evidence preview likewise opened video playback without a representative cover frame.
- **Shared implementation:** Added `extractIncidentVideoThumbnail` and `IncidentVideoThumbnail` in `ui/common/ZoomableIncidentImage.kt`. The helper uses Android `MediaMetadataRetriever` on the already-downloaded local file, requests a representative sync frame, bounds the resulting bitmap to 1280 px, releases the retriever in a `finally` block, and returns null safely when the device cannot decode the file. The UI falls back to a VIDEO placeholder and keeps playback as a separate action.
- **Dispatcher:** Incident evidence cards now display the extracted thumbnail and retain full-screen playback.
- **Requester:** Existing edit-media preview displays a thumbnail before its native video player.
- **Responder:** Existing evidence preview displays a thumbnail alongside the native video player; its cancellable download and temporary-file ownership remain unchanged.
- **Privacy and performance:** No extra storage request is made for thumbnails; extraction uses the local file already downloaded for playback. No new persistent cache, backend endpoint, storage policy, MIME type, or permission was introduced. Thumbnail decoding runs on `Dispatchers.IO` and is bounded.
- **Validation:** Expanded `tools/test_incident_media_viewer.py` to assert shared extraction, resource release, bounded frame size, fallback behavior, and coverage in dispatcher/requester/responder. Android compilation, CI, and device-specific codec verification are still required.
