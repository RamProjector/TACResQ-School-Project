# TACResQ Admin Portal

## Available sections

- **Overview:** compact operational snapshot with the exact account-directory count for the active directory filters, a protected count of recorded investigation-feed events since Manila midnight, a five-event preview from those same today's records with a shortcut that opens Activity Log filtered to the same Manila calendar day, and reachability checks for the configured Laravel, Supabase Auth, and database probes. The event count is not limited to the five preview rows, but it covers only sources integrated into the protected investigation feed; it is not a complete count of every action or denied attempt. Reachability is not an end-to-end emergency-readiness check.
- **User management:** server-side account search and role filtering, paginated results, and reason-required role changes. Admin accounts remain operator-managed and cannot be promoted or demoted from this page.
- **Security:** administrator TOTP/AAL2 controls and security guidance. A branch implementation is not proof that a production migration or setting has been deployed.
  The Security workspace also shows a five-event preview from the protected authentication investigation feed, with a refresh action and a route to the full Activity Log. The preview is limited to events currently collected by that source and is not a complete sign-in/session history; an empty result is not proof that no sign-ins occurred.
- **Analytics & reports:** aggregate incident request totals, a current-status distribution chart, daily request-volume chart, and average/median time to first assignment for 7-, 30-, or 90-day windows. Status distribution describes the current status of requests created in the selected period; it is not a chart of historical status transitions.
- **Activity log:** read-only, paginated investigation history plus a separate bounded account lifecycle history section. Its visible source inventory explains which event types are included and which remain unavailable.
- **Data & continuity:** combines the Backup & recovery and Attachment safeguards views. Both are evidence/readiness workspaces; neither controls live backups or exposes attachment contents. The former Attachment storage URL remains supported as an internal view.
- **Settings:** browser-local display and accessibility preferences, with Notifications and Privacy & data guidance kept read-only until their backend/governance requirements are verified. Authenticator and session controls are centralized in Security.
- **Help & about:** searchable operator guidance for the available Admin workspaces and their capability boundaries.

## Analytics CSV export

The Analytics & reports section can export the currently loaded aggregate report as CSV. The export includes:
- Reporting timezone and period boundaries
- Total, pending, active, resolved, and cancelled request counts
- Average and median time to first assignment
- Count of requests with a valid assignment time
- Daily request totals

The export intentionally excludes requester names, phone numbers, descriptions, incident coordinates, responder identities, and raw audit details. It exports only the same aggregate summary already returned to the Analytics & reports page; it does not issue a second query or expand the caller's data access.

## Account lifecycle safety boundary

The database transition function for suspension/reactivation remains revoked from authenticated, anon, and PUBLIC until the remaining callable, Storage, Edge Function, Laravel bridge, and same-valid-JWT regression coverage is complete. The Admin UI must not offer Suspend/Reactivate actions before that release gate is satisfied. The read-only lifecycle audit history is not evidence that account transitions are enabled.

## Operational verification

- Configure the existing Laravel runtime or the web app's VITE_SUPABASE_URL and VITE_SUPABASE_PUBLISHABLE_KEY values.
- Sign in with a linked TACResQ Admin profile and complete the required authenticator/TOTP step.
- Verify each page against a non-production environment with the matching database migrations applied.
- Confirm the Admin reports page displays an explicit unavailable state if the aggregate RPC is missing or inaccessible; never substitute sample data.
- Run the web build and Python source-contract tests in CI. Browser layout, keyboard, and screen-reader review remain separate checks.

## Audit-history filter safeguards

- Date filters use inclusive calendar dates in Asia/Manila (UTC+08:00).
- The client validates both date syntax and actual calendar validity before requesting records.
- A start date later than the end date is rejected locally; the audit query is not sent and the page shows the validation error.
- Clearing filters resets the date boundaries along with category, source, and search terms.
- The activity feed remains read-only. Filtering does not widen the protected RPC's authorization scope.

## Accessibility refinements

- Keyboard users receive a visible, high-contrast focus outline across Admin links, buttons, and form controls.
- Reduced-motion preferences suppress decorative animation and transition effects in the Admin shell.
- These CSS safeguards complement, but do not replace, manual keyboard and assistive-technology review.


## Security and reporting interface refinements

- The backup-authenticator manual setup key is masked by default. Reveal it only when needed, keep it private, and close the enrollment flow when finished.
- The backup authenticator enrollment screen still requires a six-digit verification code before the factor is considered verified.
- The daily request chart now has an expandable data table with exact date and count values for users who need precise figures or cannot use the visual chart.
- The Security and Reports sections continue to use the existing Supabase Auth and protected aggregate-report interfaces; these UI refinements do not establish deployment health or broaden data access.

## Account directory pagination

The User Management directory defaults to 25 accounts per page. Administrators can choose 10, 25, 50, or 100 rows to suit the screen size and review task. Changing the page size returns the directory to page one so the displayed range remains valid. The selected page size is a view preference for the current console session; it does not change server-side retention or account records.

The directory still applies search and role filters on the server, and pagination uses the same bounded directory endpoint. Settings → General also lets an administrator save a default page size (10, 25, 50, or 100) in this browser. Changing the Rows control in User Management temporarily changes the current console view; it does not overwrite the saved default. Invalid or older stored preference values fall back to 25. The control does not expose account suspension, administrator provisioning, or any additional account mutation.

## Overview workspace shortcuts

The Overview page provides direct shortcuts to User Management, Reports, and Activity Log. These use the same section-navigation handler as the sidebar, so the selected workspace and `adminPage` URL parameter remain synchronized and browser Back/Forward navigation continues to work. The shortcuts do not introduce new privileges or data access; each destination retains its existing authorization and loading behavior.


## Security workspace layout

The Security page heading explains the current administrator-session and authenticator scope, while Reports describes the aggregate measures and reporting period available there. Long authenticator names wrap within the factor inventory on narrow screens; factor-management actions move below the factor details on small viewports to avoid horizontal overflow. The interface remains read-only for account suspension/reactivation until the documented security release gates pass. The database transition RPC is staged, but its EXECUTE grant remains revoked from client roles. Same-valid-JWT authorization coverage, migration/deployment verification, session-revocation behavior, and the Admin workflow are not complete. Do not attempt to invoke the RPC directly or treat the existence of the function as an enabled control.

## Admin access review

The Security workspace includes a read-only **Admin access review** matrix. It summarizes the current portal-level capabilities, the Admin + AAL2 + TOTP gate on protected Admin RPCs, the ordinary-role change restrictions, and operations that remain unavailable. The current portal uses one Admin application role; it does not create separate Auditor, Security Admin, or User Manager roles.

The matrix is a repository-backed capability summary, not a live scan of every RLS policy, API route, Edge Function, Storage object, or individual user's effective permissions. Operational permissions for requesters, responders, drivers, and dispatchers remain separately enforced by their server-side policies. Admin access does not implicitly grant dispatch or field-unit powers.

## Mobile account directory navigation

On narrow screens, the account directory remains horizontally scrollable so all five data columns stay available without compressing names, email addresses, and role information into unreadable cells. The first Account column stays pinned while the other columns scroll, preserving the identity context for each row. The table's scroll region remains keyboard-focusable; use Tab to reach it and the horizontal scroll controls provided by the browser or trackpad. This is a presentation-only change and does not alter directory queries or account data.


## Settings workspace — personal preferences

The Admin navigation includes a Settings workspace for preferences scoped to the current browser. Interface density (comfortable or compact), the default account-directory page size (10, 25, 50, or 100), reduced motion, high contrast, and contextual-help visibility preview immediately. Select **Save preferences** to persist them in this browser's local storage; the page indicates when edits are unsaved. **Reset defaults** restores the default presentation values. These preferences do not alter account permissions, organization-wide policy, emergency notification delivery, or other users' settings. If browser storage is unavailable, the page reports that the preferences could not be saved.

The Settings page also explains current capability boundaries:
- Privacy notice and data-rights request workflows are not published or available in this Admin workspace. The page does not invent a controller contact, legal retention period, or deletion action.
- Emergency notification preferences are not configurable here. No quiet-hours or suppression control is shown because a verified preference-enforcement service is not connected to the Admin portal.

## Help & About workspace

The Help & About section explains the purpose and limitations of Overview, User Management, Security, Reports, and Activity Log, with direct links to each workspace, including Settings and Admin access review. It identifies the Admin portal as a privileged administration interface rather than a dispatch console and does not claim an unconfigured support contact or release version.

Contextual question-mark disclosures in Settings work with pointer, keyboard, and touch interaction through native disclosure controls. Their explanatory content is optional and can be hidden using the contextual-help preference. Important capability limitations remain visible in the page content and are not tooltip-only.


### Settings subpages

Settings is divided into URL-backed subpages: **General**, **Accessibility**, **Notifications**, and **Privacy & data**. The selected subpage is represented by the `adminSettings` query parameter and is restored by browser Back/Forward navigation. General and Accessibility expose the working local display preferences. Notifications and Privacy & data explain the currently unavailable controls and do not present inert toggles or promise unsupported data-rights operations. Authenticator enrollment, factor management, and session assurance have one home in the Security workspace.


## Contextual help across core workspaces

Overview dependency reachability, User Management, Reports, and Security include question-mark help disclosures beside their section headings. The disclosures explain important measurement, permission, and coverage boundaries. They use native disclosure behavior, so the same information can be opened by pointer, keyboard, or touch; they are not hover-only tooltips.


## Reviewing an account from User Management

- Use **View details** on a directory row to expand a read-only summary without entering a privileged role-change flow.
- The summary displays only fields currently returned by the protected Admin directory: profile identifier, account role, operational duty status, and account creation time.
- Duty status describes field availability/progress; it is not an account-enabled, sign-in, or suspension state.
- The directory does not currently provide a complete authentication history or account activity timeline. Use Activity Log only for the event sources and coverage explicitly shown there; do not infer that missing events did not occur.
- Use **Change role** separately when a role correction is necessary. The existing confirmation, fresh account read, database authorization, and audit-reason requirements remain in force.


## Activity Log CSV exports

The Activity Log provides two exports. **Export this page** downloads the currently loaded page (up to 25 events). **Export all matches** re-reads every page using the same search, category, source, date, actor, target, and incident filters, with a 2,000-event ceiling. Larger result sets are refused rather than silently truncated; narrow the filters and retry. If the total count changes while the export is being collected, the export is cancelled to avoid presenting a visibly inconsistent result as complete. The CSV includes event reference, UTC timestamp, source, category, event type, actor, target, incident reference, and summary; expanded technical details and the separate account-lifecycle history are excluded. This is an operator investigation convenience, not a complete immutable audit archive or personal-data export. Because events can change while pages are fetched, treat it as a point-in-time best-effort export and preserve provider-side records for formal retention.

## Activity Log date-range shortcuts

The Activity Log includes **7 days**, **30 days**, and **90 days** quick ranges. Each preset includes the current Manila calendar date and the preceding calendar days, and updates the existing server-side date filters. The selected range is exposed with an accessible pressed state. Manual From/To dates remain available, and Clear filters removes the date range along with the other active filters. These shortcuts do not change the event sources or expand audit coverage.


## Reports refresh and export feedback

The Reports workspace shows when the currently displayed aggregate was retrieved, formatted in Asia/Manila time. Changing the reporting period or refreshing clears the previous retrieval timestamp and export notice while the next response loads, preventing stale metadata from being presented as current. CSV export reports the prepared filename through an announced status message; if the browser cannot prepare the file, the page displays a recoverable error. The export continues to contain only the aggregate data already returned to the page. Browser download completion itself is not verified by the application.


## Security status refresh behavior

Starting a manual or automatic MFA status refresh clears the previously displayed session/factor snapshot and its retrieval timestamp. The workspace shows a checking state until the new Supabase Auth read succeeds, or an explicit unavailable error if it fails. This prevents an older assurance level or factor inventory from remaining visible as though it were the result of the in-progress refresh.

## Security status freshness

The live Security workspace displays the time its Supabase Auth MFA session and authenticator-factor snapshot was successfully retrieved, formatted in Asia/Manila time. Use **Refresh status** before reviewing factor inventory or interpreting the displayed assurance level. A failed refresh clears the prior snapshot and timestamp rather than presenting stale security state as current. Privileged factor actions continue to re-read and verify the current TOTP/AAL2 state immediately before acting.


## Activity Log refresh timestamp

The Activity Log refresh timestamp is cleared when a new filter query begins, when the date range is invalid, or when the current query fails. It is set again only after the active investigation-history query succeeds. This avoids showing the previous query’s retrieval time as though it applied to newly selected filters. The independently paginated account-lifecycle history retains its own loading and error state.


## Overview dependency-check freshness

When an Overview dependency check starts, the previous three-probe snapshot and any prior diagnostic error are cleared. The page shows a checking state until the current probe completes; a failed probe shows an unavailable message instead of retaining an older reachable/unavailable result as though it were current. The timestamp shown beside the dependency summary belongs to the successful probe response. This remains a reachability check only and does not establish emergency-service readiness.


## Mobile Admin navigation

On tablet and mobile widths, use the menu button in the top bar to open the navigation drawer. The drawer presents the full section labels in a vertically scrollable list; select a section to navigate and close the drawer. The active section is identified visually and with `aria-current="page"`.


## User directory retrieval freshness

When the account directory starts loading a new page or applies a new search/role filter, its previous successful-retrieval timestamp is cleared. The timestamp returns only after the active directory request succeeds, so it is not presented as the retrieval time for a different page or filter. Any expanded read-only account detail panel is also closed when a new directory request begins; review the returned row again after the request completes.


## Account lifecycle history retry

The Activity Log's account suspension/reactivation history is loaded independently from the main investigation feed. If that source fails, use **Retry lifecycle history** in the lifecycle section to request that history again without resetting the main feed's search, date range, category, source, or page. The retry does not create or modify account-status records; it only re-reads the existing protected history endpoint.


## Account lifecycle history refresh behavior

When the lifecycle history page is changed or retried, the previous page's rows and count are cleared while the new protected read is in progress. A successful response repopulates the requested page and its timestamp; a failed response leaves an explicit unavailable state rather than showing rows from the prior request.

## Account lifecycle history freshness

The suspension/reactivation history displays its own last-successful-retrieval time in Asia/Manila. That timestamp is cleared whenever a new lifecycle page load or retry starts, and is restored only after the requested page succeeds. It is independent of the main investigation feed's retrieval timestamp. If the requested page becomes invalid because records were removed, the interface moves to the last valid page and retrieves that page before showing a fresh timestamp.


## Account directory refresh visibility

When a new account-directory request starts, the previous page's rows and total are cleared along with its retrieval timestamp. The directory shows its loading state until the active protected request succeeds or reports an error. This prevents accounts matching an earlier page or filter from being mistaken for the results of the current selection.


## Activity Log filter transition behavior

When an Activity Log filter or page changes, the previous event rows, count, expanded detail, and successful-retrieval timestamp are cleared immediately, before the search debounce and protected request. The loading state covers that transition. This avoids presenting records from the previous filter as though they match the newly selected criteria.


## Security status refresh behavior

Refreshing the current MFA/factor snapshot clears prior action notices and errors and closes any outstanding factor-removal or global-sign-out confirmation prompt before the new Supabase Auth reads begin. Review the refreshed factor inventory and session assurance state before starting a privileged factor action. An in-progress backup enrollment is not silently cancelled by refresh; use its explicit cancellation control when abandoning enrollment.


## Audit reference copy feedback

The copied-reference confirmation and clipboard error message are cleared whenever the investigation query, filters, date range, or page changes. This keeps copy feedback tied to the result set currently displayed rather than implying that an item on a previous page or filter is still available. If clipboard access is blocked, the technical reference remains selectable for manual copying.


## Analytics period changes and refresh

Changing the reporting period or selecting Refresh report immediately clears the previous aggregate values, retrieval timestamp, and CSV export feedback while the new request is pending. Export remains unavailable until the selected period has returned successfully. This avoids presenting the previous period's figures or export notice as belonging to the newly selected reporting window.


## Security action completion feedback

After a backup authenticator is verified, a factor is removed, or a pending enrollment is cancelled, the Security workspace refreshes its Supabase Auth snapshot first and then displays the success notice. The refresh clears older notices by design, so the completion message is intentionally published only after that refresh finishes. This is UI feedback for the completed action; the refreshed snapshot remains the source for current factor status.


## Unsaved display preference protection

Display and accessibility preferences preview immediately but are saved only when **Save preferences** is selected. If edits remain unsaved, switching Admin sections, Settings subpages, or using browser Back/Forward asks for confirmation before discarding them. Declining a browser-history navigation keeps the current workspace and restores its URL. Leaving or reloading the browser page also triggers the browser's standard unsaved-changes warning. Saving preferences clears the warning; confirming discard immediately restores the last saved values in the current session.


## Audit clipboard asynchronous feedback

Copy confirmation and clipboard errors are shown only while the referenced event remains in the currently rendered investigation result set. The visibility check uses the feed's `event_id` reference, the same identifier passed to the copy action. If a clipboard operation finishes after filters or pagination have replaced that result set, its late completion does not restore stale feedback for an event that is no longer displayed. The copy operation itself remains read-only.


## Independent account lifecycle history refresh

The Account suspension and reactivation panel includes its own **Refresh history** action, available after successful reads and empty results as well as a **Retry history** action when the source is unavailable. It re-reads only the protected lifecycle-history endpoint and keeps its loading, error, result count, and last-checked timestamp separate from the main investigation feed. It does not create, change, or reactivate accounts.


## Activity Log app-action source

The Activity Log's seventh source, **App actions**, is a metadata-only record of selected server-confirmed actions: incident chat-message sends, notification-read changes, and field-unit duty-status changes. These events are not click tracking. The Admin projection exposes bounded action metadata and references, not message text, attachment contents, credentials, or tokens. When an event is expanded, nested metadata fields are displayed as labeled values (for example, message kind or a duty-status transition) rather than being hidden as an unavailable object. This source does not represent every action in the application and must not be described as a complete user-activity history.


## User directory query consistency

The User Management table displays rows only when their result key matches the active page, page size, debounced search, and role filter. When any of those selections changes, the prior result set is hidden immediately—even before the next request effect begins—and the table reports that account results are updating. The retrieval timestamp is set only after a valid response for the active selection. This is a presentation/freshness safeguard; it does not change the protected directory endpoint or its authorization rules.


## User directory recovery and assistive status

If the protected account-directory request fails, the table's unavailable state includes a **Retry account directory** action beside the message, in addition to the page-level Refresh data action. Both repeat the existing read-only directory request; neither changes account data. The scrollable results region exposes its busy state while a request or filter transition is pending, and the table is associated with the directory status announcement.

## Spreadsheet-safe report exports

The aggregate incident CSV export preserves numeric metric cells as numeric values and neutralizes text cells that begin with spreadsheet formula characters (=, +, -, or @), including when preceded by whitespace or control characters. CSV quoting remains in place for delimiters and embedded quotation marks. This reduces formula-injection risk when operators open exported reports in spreadsheet software; it does not change the report's data scope or make the file a trusted executable-free document in every spreadsheet application.

## Analytics report recovery

When the aggregate analytics request fails, the report shows the returned error and an inline **Retry report** action. Retry repeats the existing read-only analytics request for the selected Manila-time period. A failure is not automatically attributed to an undeployed endpoint: operators should first check connectivity and access; if it persists, the system maintainer can verify service deployment and reachability. The retry does not change report scope or application data.

## High-contrast display preference

The browser-local **High contrast** preference now increases contrast across more of the Admin workspace, including secondary text, table cells and borders, settings navigation, form controls, and keyboard-focus outlines. This is a presentation preference only; it does not alter account permissions, security policy, or backend data.

## Operating-system motion and accessibility toggles

The Admin workspace also honors the browser's `prefers-reduced-motion` media preference. This applies reduced transitions and animation even if the Admin-specific browser preference is left off. When High contrast is enabled in Admin Settings, the preference toggle controls themselves receive stronger text, checkbox, and keyboard-focus treatment. These presentation aids complement—but do not replace—operating-system accessibility settings or a formal accessibility audit.

## Role-change dialog scrolling

When an administrator opens the privileged role-change dialog, background page scrolling is locked so the underlying account directory cannot move while the dialog is active. Closing the dialog restores the body's previous inline overflow setting. Keyboard focus trapping, Escape handling, and focus return to the invoking control remain in place.

## Accessible security-action confirmations

The inline confirmation controls for removing an authenticator factor and signing out all devices are exposed as polite, atomic live regions. Screen readers should be notified when the confirmation choices appear without interrupting the operator with an assertive alert. The actions still require the existing server/session authorization checks; this is an announcement improvement, not a change to permissions or action scope.

## Audit history high-contrast display

The browser-local **High contrast** preference also applies to the dedicated Audit history workspace: coverage disclosures, filters, event cards, expanded event details, selected date presets, pagination controls, and technical-reference actions receive stronger text, surface, border, and keyboard-focus contrast. This remains a display-only preference and does not change audit data, access controls, or event coverage.

## Analytics refresh accessibility status

The Request performance panel exposes its loading and refresh state through the aria-busy attribute while the selected reporting period is being retrieved. Its existing polite loading announcement and error alert remain in place, so assistive technology can identify that the report is updating without treating the entire panel as a new alert.

## Audit history refresh accessibility status

The main Audit history workspace exposes its query and refresh state through the aria-busy attribute while its filtered event feed is being retrieved. The existing polite activity-loading status and error alert remain in place. Account lifecycle history continues to expose a separate busy state because it is fetched and paginated independently.

## Pending authenticator enrollment teardown

If an administrator leaves the Security workspace while a backup TOTP factor is still unverified, the component attempts best-effort removal of that pending factor. Teardown now contains both asynchronous unenrollment failures and synchronous client-initialization failures so navigation does not create an unhandled promise rejection. Because the view is already unmounted, this cleanup cannot present an interactive retry; the next Security status retrieval remains authoritative. Operators should verify the registered-factor inventory after returning to the workspace if an interrupted enrollment is suspected. On the initial sign-in MFA gate, choosing **Sign out** during enrollment now waits for any in-flight preparation and removes only the pending factor created by that gate before ending the session. If cleanup fails, the gate remains available and reports the error so the operator can retry; signing out from a verified-factor challenge does not remove an existing factor.

## Searchable Admin Help Centre

The Help & About workspace includes a browser-local search across its four operator-guidance cards: Overview and dependency reachability, User Management, Security and authenticator protection, and Reports/Activity Log. Search matches topic keywords and multi-word queries, hides nonmatching cards, and presents a no-results explanation when nothing matches. Search does not query account data, audit events, or backend services; it only filters the static guidance already displayed in the Admin portal. The search field and result feedback are keyboard accessible and use a polite status announcement.

## Admin workspace navigation focus

When an administrator changes workspace through the Admin navigation or browser Back/Forward, keyboard focus moves to the new workspace heading after the view updates. Moving between Settings subpages also focuses the Settings heading so the changed context is announced without forcing keyboard users to tab through the sidebar again. The heading is programmatically focusable but does not add another normal Tab stop. Initial page load does not steal focus.

## Audit history pagination announcements

The main investigation history and the separate account lifecycle history expose their current result range/page through polite live status text. Screen-reader users should hear the updated page/range when they move between result pages; the page controls remain independently labeled for each history list. These announcements report the currently rendered pagination state and do not imply that either feed is a complete audit record.

## Activity Log CSV export

The Activity Log's **Export this page** action downloads only the currently loaded investigation page (up to 25 events) and respects the active search, category, source, date, actor, target, and incident filters. It exports event reference, UTC timestamp, source, category, event type, actor, target, incident reference, and summary; expanded technical-detail payloads are intentionally omitted. Account lifecycle history is a separate paginated reader and is not included. To export a larger result set, narrow the filters and export each page separately. Text cells are quoted and formula-prefixed values are neutralized for spreadsheet safety. This is an operator convenience, not a complete legal/audit archive export.

## Investigation source coverage states

The Activity Log queries eleven source readers through the protected feed, but this does not prove that every source writer or provider setting is active. The source disclosure distinguishes an integrated reader from event-capture configuration: Supabase Auth Postgres capture remains conditional on the optional project setting, which the page does not verify. App-action records are written for the selected server-confirmed message-send, notification-read, and field-unit duty-status events only; they are not comprehensive activity monitoring. Laravel route-role denials, re-authentication failures, and suspended-account rejections are recorded as best-effort API-operation events with verified local-account attribution; direct Supabase/PostgREST RPC/table/Storage denials are not comprehensively captured. FCM delivery attempts are included from the server-side ledger, but provider acceptance is not proof of handset receipt, display, or acknowledgement. Device-security events are read from the trusted event writer, while hosted deployment and full operational client-path coverage remain unverified. For every source, an empty query result means only that no matching records were returned for the selected filters and period. It is not a writer-health check and must not be interpreted as proof that no activity occurred. Direct-client API/Storage activity remains outside Laravel API telemetry. If a source is unavailable, use the explicit error state; do not substitute sample events or infer source health from a zero count.

## Privacy & Data workspace boundary

Settings → Privacy & data now provides operator guidance on data-subject rights, an interim manual handling procedure, and the release gates for a future online request centre. It is not a request intake form, case register, legal determination, or fulfillment interface. The page intentionally does not invent a controller identity/contact, publish an unapproved privacy notice or retention period, collect identity documents, or expose personal-data export, correction, erasure, blocking, or retention controls.

Until the project owner approves the privacy notice, controller/contact details, identity-verification procedure, request categories, response-time policy, retention schedule, and restricted case register, direct requesters only to the currently approved official channel. Record minimum necessary information in an owner-approved restricted register; do not place identity evidence, precise incident locations, emergency narratives, or attachments in general Admin notes or chat. Route decisions to the designated privacy decision-maker and preserve the rationale and action history. Assess each request against applicable legal grounds and operational/records-preservation obligations rather than treating every request as automatically grantable.

The aggregate Reports CSV is not a personal-data access or portability response. Any future online workflow requires a restricted case model, per-request authorization, secure evidence handling, processor/source mapping (including database, Storage, Laravel, notifications, and backups), audit history, and privacy/security review. The UI links to the Philippine National Privacy Commission's [data-subject rights guidance](https://privacy.gov.ph/data-subject-rights/) and [Implementing Rules and Regulations](https://privacy.gov.ph/implementing-rules-regulations-data-privacy-act-%202012/); project-specific legal commitments still require owner approval and qualified review.

## Dependency reachability and monitoring boundaries

The Overview → Dependency reachability panel performs three bounded, on-demand browser checks: Laravel `/up`, Supabase Auth `/auth/v1/health`, and the fixed-result, data-free `api_dependency_health` RPC using the current Admin session. Each check has a five-second timeout. The result is reachability at the observation time only; it does not establish business-service readiness or end-to-end emergency response.

The panel explicitly lists capabilities that are **not monitored by these probes**: FCM push delivery, mapping/routing, Storage attachment operations and integrity, the end-to-end SOS/dispatch/responder workflow, and persistent scheduled monitoring/alerting. “Not monitored here” is a coverage statement, not a provider health result. Do not interpret it as healthy, degraded, unavailable, or configured. A timeout is also not conclusive proof of an outage.

Do not trigger synthetic SOS, assignment, notification, or upload actions from a health check. Future probes require a separately reviewed safe test strategy, ownership, rate limits, data isolation, and evidence retention. No provider credentials or secrets should be displayed in the Admin UI.

## Recovery & continuity workspace

The Admin sidebar includes a **Recovery & continuity** workspace. It links to the repository's operator procedures for PostgreSQL logical exports, Storage object copies, FCM operations, and isolated restore drills. It also includes an append-only, TOTP/AAL2-protected **operator recovery evidence register**. Administrators can record a backup reference, checksum-verification event, isolated restore-drill outcome, or recovery-configuration review. The server derives the submitting administrator from the authenticated session; callers cannot attribute an entry to another account.

The register records operator attestations only. It does not connect to a backup scheduler, provider snapshot inventory, off-site destination, Auth identity recovery, Render deployment evidence, or provider-side restore verifier. A reference string is not proof that an artifact exists; a submitted SHA-256 digest is not proof that downloaded bytes match it; and a recorded restore-drill result is not independent reviewer acceptance. Backup freshness, off-site copy, restore success, and achieved RPO/RTO therefore remain unmeasured or unverified until evidence is independently checked. Never paste credentials, signed URLs, access tokens, personal data, or precise incident details into references or notes.

Important recovery boundaries shown in the workspace:

- PostgreSQL schema, data, and custom roles are separate logical export components. Supabase-managed Auth and Storage schemas are not included.
- Storage object bytes must be copied and restored separately; database metadata does not recover deleted attachments.
- Auth identities, MFA/provider settings, project secrets, redirect configuration, and Storage policies require separate supported recovery paths.
- Git preserves source history, not the Render runtime configuration. Treat Render filesystems as ephemeral unless a persistent disk is independently verified; do not use them as the only backup destination.
- The FCM runbook documents that the deployed web-service startup does not itself launch the dispatcher, scheduler, or worker. Credentials alone do not prove queue execution or device receipt.
- A restore drill must use an approved isolated target, contain external side effects, validate database and Storage integrity plus application authorization, and receive reviewer acceptance. Never test restore against production.

The page performs no exports, copies, restores, provider probes, scheduling, or configuration changes. Before any live backup/restore integration is added, approve ownership, target and destination, encryption/key recovery, access controls, retention, evidence storage, and production-change boundaries. Use the [backup and disaster-recovery research plan](security/backup-disaster-recovery-research-and-implementation-plan.md) and [isolated restore-drill checklist](security/isolated-restore-drill-checklist.md) as the source procedures.

## Attachment safeguards

The **Data & continuity → Attachment safeguards** view provides read-only incident-chat image safeguards and known evidence gaps. It is not a media browser and must never expose attachment bytes, object paths, signed URLs, message contents, or coordinates to an administrator solely because of the Admin role.

The page presents the last repository-recorded live bucket inspection date (22 November 2026) as historical evidence, not a current provider check. That inspection recorded a private `incident-chat-attachments` bucket, a 5 MiB limit, JPEG/PNG/WebP allowlist, and authenticated INSERT/SELECT policies without authenticated UPDATE/DELETE. Re-check the provider before relying on those values for an operational decision.

Important implementation limits:

- The repository contains a private upload-reservation ledger and a reservation-aware Storage policy. The migration default leaves strict reservation enforcement disabled for staged compatibility with older clients. The Admin page does not query the live policy switch; do not claim strict enforcement is active until an authorized operator verifies it.
- Upload reservations do not establish a daily byte budget, approved retention period, or cleanup schedule. No automated orphan-cleanup worker is approved. Do not enable client DELETE or delete objects based only on an unreferenced row.
- The report-only SQL inventory classifies object/message/reservation metadata and aggregate counts. It deliberately omits paths and payloads and performs no writes. It does not download or hash object bytes.
- Real HTTP Storage upload/download acceptance and Android device acceptance remain separate release gates. SQL policy replay alone is not an end-to-end Storage API test.
- Object bytes require a separate encrypted backup and isolated restore test; database metadata alone cannot recover attachments.

Before any cleanup or retention feature is implemented, the project owner must approve the retention basis, grace period, storage budget, deletion authority, and a bounded/audited service-side process. Keep cleanup disabled until those decisions and tests are complete.


## Admin workspace layout and form usability

The desktop Admin sidebar is an independently scrollable region when its navigation exceeds the viewport. At tablet and mobile widths, navigation becomes an overlay drawer: the main workspace remains full width, the drawer scrolls independently, and a backdrop plus Escape key closes it. The drawer locks background page scrolling while open and restores the previous scroll behavior when closed. The security note and version information remain available in the drawer.

Admin sections use one primary panel surface. When a subsection is nested inside a panel, it is presented as a heading/content group separated by a divider rather than another bordered panel. Small information groups and metric collections should not add repeated card borders or shadows inside the parent surface. Content tiles should size to their content instead of stretching to the tallest neighboring tile.

Forms follow a consistent vertical sequence: visible label, concise hint when needed, control, then inline validation or status feedback. Labels remain visible while editing; placeholders are examples, not replacements for labels. Related radio buttons and checkboxes should be grouped with a fieldset and legend. Use a single column for ordinary data-entry flows; use multiple columns only for short, independent fields where the reading order remains clear. Form controls must stay within their parent width, long labels and help text must wrap, and actions should remain aligned with the form content.

Icons and symbols are decorative unless they convey a state or action. Keep them vertically centered with their associated text, prevent flex/grid shrinkage, and provide enough inset spacing that neither the icon nor the focus outline touches or clips against the panel edge. Preserve visible keyboard focus, touch scrolling, text enlargement, and reflow. These are implementation safeguards, not a substitute for browser-based keyboard, zoom, and screen-reader acceptance testing.


## Admin scrollbar visibility and minimal panel hierarchy (2026-11-25)

The Admin workspace styles its intentional scroll regions with a thin, high-contrast-enough thumb and track in both the standard scrollbar properties (Firefox and supporting browsers) and WebKit scrollbar pseudo-elements. The targeted regions are the desktop sidebar, mobile section navigation and Settings tabs, horizontally scrollable data tables and analytics bars, the bounded analytics data table, modal content, and any future element explicitly marked with `data-scrollable="true"`. Vertical sidebar and modal scroll regions reserve a stable gutter where the platform uses classic scrollbars. Forced-colors mode returns scrollbar colors to the user agent.

Scrollbar styling improves the visual affordance that more content is available; it does not override operating-system/browser settings that automatically hide overlay scrollbars. Users can still scroll with touch, trackpad, wheel, keyboard where the region is focusable, or the browser's native scrollbar. Do not add a horizontal page scrollbar to ordinary text or form content. Keep horizontal overflow local to content that genuinely needs two-dimensional presentation, such as data tables and chart plots, while the surrounding page reflows.

Audit history, coverage, filters, lifecycle information, event rows, and expanded metadata use a flatter hierarchy: one workspace surface, grouped headings, whitespace, and dividers. Reserve bordered cards for independently actionable objects rather than wrapping every explanatory block in another panel. This reduces visual competition and makes the primary task area easier to scan.

The reflow boundary follows WCAG 2.2 SC 1.4.10: ordinary content should work at a 320 CSS-pixel viewport without two-dimensional page scrolling; genuinely two-dimensional content such as data tables may use its own contained scroll region. Reference: [W3C Understanding Reflow](https://www.w3.org/WAI/WCAG22/Understanding/reflow). The CSS fallback uses [MDN scrollbar styling guidance](https://developer.mozilla.org/en-US/docs/Web/CSS/::-webkit-scrollbar) alongside the standardized `scrollbar-width` and `scrollbar-color` properties. These changes are presentation improvements and source-contract checks only; browser/device checks are still needed to confirm actual scrollbar visibility on Windows, macOS overlay-scrollbar settings, Linux, and touch devices.


## Workspace navigation quality-of-life controls

On the User Management workspace, press `/` while focus is outside an editable control to focus and select the account search field. The shortcut is inactive on other Admin pages and while a role or account-lifecycle dialog is open. It does not intercept the slash key while typing in an input, textarea, select, or editable region. The visible `/` key hint is a reminder, not a required interaction; the search field remains available by pointer and normal keyboard navigation.

On long pages, a Back to top control appears after the page has been scrolled down. It returns the operator to the workspace header, uses smooth scrolling by default, and switches to immediate scrolling when the Admin reduced-motion preference is enabled. The control is fixed above page content, keeps a clear focus indicator, and accounts for mobile safe-area insets.

These helpers are local navigation only. They do not change account data, permissions, query scope, or server behavior.


## Collapsible desktop navigation and mobile drawer

The desktop Admin sidebar can be collapsed from the control beside the sidebar brand. The sidebar becomes a compact icon-only rail while the workspace expands to use the available width. Section icons, active-page state, accessible navigation names, and per-item tooltips remain available in the rail. The same control remains visible and changes to an expand action; keyboard focus stays on the control after the layout changes. The selected section and its URL are unchanged. The collapsed preference is stored locally in this browser and restored on the next visit; if browser storage is unavailable, the control still works for the current page session.

At tablet and mobile widths, the desktop collapse control is replaced by a menu button in the top bar. It opens the same navigation as a left-side drawer over the full-width workspace. The drawer has its own vertical scroll region, a visible close control, a dimmed backdrop, and Escape-key dismissal. Choosing a section closes the drawer and preserves the existing route/navigation behavior. Background page scrolling is locked while the drawer is open. If the desktop rail was saved as collapsed, the mobile drawer still displays the full navigation labels.

The desktop rail transition and mobile drawer animation respect reduced-motion preferences. Keyboard focus remains visible, the drawer receives focus when opened, and Escape returns focus to the menu trigger. These controls change only presentation and navigation visibility; they do not alter authentication, permissions, account data, or available Admin capabilities.


## Account directory action clarity and row scanning

Repeated actions in the account directory include the affected account's name in their accessible labels, so assistive-technology users can distinguish identical controls across rows. The visible button labels remain concise. Table rows receive a restrained hover/focus-within surface to help track a row across wide columns; this is only a reading aid and does not encode role, account status, or duty status. Expanded account details retain a separate background and the existing explicit status text. Motion on row highlighting is removed when reduced motion is requested.

## User Management account activity preview

Expanded account details can load a compact, read-only activity preview for the selected profile. The preview reuses the existing `api_admin_list_investigation_events` RPC and therefore retains its Admin TOTP/AAL2 requirement and source-specific minimization. It makes two bounded reads (five events where the profile is the actor and five where the profile is the target), deduplicates overlapping event IDs, sorts by event time, and displays at most ten recent rows.

The preview is on demand; opening account details does not automatically query the investigation feed. It shows the event summary, source, and Asia/Manila timestamp only. It does not display raw event details, request payloads, coordinates, contact data, messages, attachment contents, or secrets. A zero-result message means no matching rows were returned by the currently integrated sources; it is not proof that the profile has no activity. Coverage, source retention, and optional Auth Audit Log availability remain limitations. For a full filtered investigation, use the Activity Log workspace.

If the Admin session no longer satisfies the RPC's TOTP/AAL2 requirement, the preview reports the protected read failure rather than falling back to an unprotected query. Closing the expanded account row cancels the active preview state. This preview does not alter account status, role, duty status, or audit records.

## Global device-security events and alerts

The Security workspace now includes a global, newest-first event stream alongside the device inventory. It calls the existing protected `device_security_admin_list_events` RPC with a null device ID and uses bounded 25-row pagination. Each row shows the server-recorded event type, account label when available, a shortened device reference, source, reason when the event type permits it, event severity, timestamp in Asia/Manila, and whether the recorded operation terminated Auth sessions.

The global stream is separate from the per-device Verification history panel. A zero-row response means the integrated `device_security_events` source returned no matching rows; it does not prove that no suspicious activity occurred. A failed read is shown as an error with an explicit retry, not as an empty result. Severity is the event writer's classification and is not a confirmed compromise verdict. The view does not create detections, change device trust, suspend accounts, or revoke Auth sessions.

The database RPC remains the authorization boundary. The browser does not query the device-security table directly or receive public keys, proof material, tokens, or raw verifier payloads. The global view does not imply that all authentication, API, network, or application errors are covered by this device-event source.

## Activity Log API failure and rejection views

The Activity Log offers quick views for **API failures** and **API rejections**. Both reuse the existing TOTP/AAL2-protected investigation reader and restrict results to the `api_operation_logs` source. The failure view searches the recorded `failure` outcome; the rejection view searches the recorded `rejected` outcome. The event details retain the allowlisted provider, operation, outcome, HTTP status, duration, error code, and correlation/session references where present.

These views cover Laravel bridge/worker telemetry only. They do not include direct Android or browser Supabase calls, direct Storage operations, provider Auth external logs, or every application exception. The API-operation audit writer is best-effort and may be absent if its server-side configuration is unavailable. An empty result is not proof that no errors occurred. Use the source and date filters to narrow the records; do not interpret this as a complete error-monitoring or alerting service.


## Activity Log push-delivery investigation

The Activity Log includes **Push delivery** and **Push failures** quick views backed by the protected Admin investigation RPC and the server-only `fcm_delivery_attempts` ledger. It shows the notification reference, recipient profile, attempt count, status, last-attempt/update time, next retry time, and sanitized error code. Device registration tokens and provider payloads are never exposed. The ledger distinguishes `claimed`, `sent`, `failed`, `permanent_failure`, and `invalid_token` outcomes. A `sent` record means the provider accepted the message; it does not prove that a handset received or displayed it or that a user acknowledged it. The view does not start the worker, retry a message, change notification eligibility, or suppress emergency notifications. Worker scheduling and physical-device delivery remain independent operational checks.


**Recovery evidence safety:** Enter an approved non-secret provider or drill reference only. The form and database reject HTTP(S) URLs in references and notes to reduce accidental retention of signed links or credential-bearing URLs. Do not paste access tokens, signed URLs, private attachment paths, or credentials into the register.

## Attachment safeguards — live metadata snapshot

The Attachment safeguards view now includes a protected live aggregate inventory. Refresh it to retrieve the bucket's current visibility/configuration and counts for stored objects, message references, pending uploads, orphan candidates, metadata mismatches, missing objects, and reservation state. The snapshot is read-only and does not expose individual object paths or media. A clean metadata snapshot is not proof of byte integrity or successful upload/download. It also does not replace an encrypted off-site object backup or an independent restore drill. The migration remains staged in PR #370 and must be reviewed and applied through the approved deployment process before the panel can load in a hosted environment.
