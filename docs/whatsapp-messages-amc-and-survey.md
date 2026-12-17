# WhatsApp Messages: AMC reminders, follow-up reminders from the CRM, and the feedback survey link

These features live on the **WhatsApp Messages** page (manual Click to Chat: the
browser opens `wa.me` with the message filled in and the employee presses Send
in WhatsApp). Nothing is sent by the CRM or by a WhatsApp provider from this
page, and the page never says a message was sent - only "opened".

## 1. AMC reminders from CRM Opportunities

### How an employee uses it

1. WhatsApp Messages > **AMC Reminders from CRM** (the other button, *Upload a
   spreadsheet*, is unchanged and still has its own AMC Reminder type).
2. Search and tick the Opportunities to remind (customer, contact, phone,
   product or Opportunity title; phone numbers match however they were typed). Each row shows what is missing, if anything.
3. **Prepare messages.** The CRM is read again for exactly those Opportunities.
4. Review: each message and recipient is previewed, can be edited, skipped or
   opened. **Opened = WhatsApp opened with the text filled in.** Press Send in
   WhatsApp yourself.
5. *Refresh from CRM* re-reads the chosen Opportunities. While the page is open
   and visible, they (and the opt-out answer) are re-read automatically once
   they are about 8 minutes old, so Open normally works first time. Edits and
   "opened" marks are kept for Opportunities whose data did not change; for
   changed ones the message is rebuilt from the new data and the page says so.
   A chat is never opened from data older than 10 minutes (a hidden tab, say):
   that click refreshes instead and you review and click again. Nothing is
   ever opened or sent automatically.

### Where the data comes from (no second copy)

| Reminder field | CRM field |
|---|---|
| Contact name `{{name}}` | `Opportunity.contactPerson` |
| Mobile number | `Opportunity.contactPhone` (no fallback to the Lead's phone) |
| Email (returned, not used in the message) | `Opportunity.contactEmail` |
| Customer / company | `Lead.companyName` |
| AMC start `{{amc_from}}` | `Lead.amcFromDate` |
| AMC end `{{amc_to}}` (also `{{amc_expiry_date}}`) | `Lead.amcToDate` |
| Products `{{amc_products}}` | names of `Opportunity.opportunityProducts` (batteries are **not** included) |
| Opportunity reference | `Opportunity.title` |

Dates are shown as `31 March 2027`. A missing or invalid value is never
replaced: the row shows the reason and cannot be opened (unless the employee
deliberately removes that placeholder from the message).

### Which Opportunities are "AMC Opportunities"

Those **assigned to the AMC source employee**, in any stage. The employee is
found by name, default `hyd amc - support` - compared ignoring case, leading and
trailing spaces and repeated spaces, but nothing else (a different dash or word
is a different employee) - or by id when the id is configured (preferred: it
survives a rename and wins over the name). The link is
`Opportunity.assignedEmployee` (`opportunities.assigned_employee_id`).

The page distinguishes three situations:

1. employee not found / name matches several / bad id - "The AMC list is not
   available: ..." and nothing is listed (HTTP 200, `sourceAvailable=false`);
2. employee found, nothing assigned - an empty list that names the employee;
3. the read itself failed - an error with a Retry button.

### Configuration (backend, e.g. Render environment)

| Variable | Meaning | Default |
|---|---|---|
| `CRM_AMC_SOURCE_EMPLOYEE_NAME` | name of the AMC source employee | `hyd amc - support` |
| `CRM_AMC_SOURCE_EMPLOYEE_ID` | the employee's id; wins over the name when set | empty |

The id is the `id` shown by `GET /api/employees` (ADMIN), or in the employees
table.

### Access (read this)

`GET /api/opportunities` is limited to the caller's own/team records, so an
ordinary employee cannot see another employee's Opportunities through it. To
make this feature work for everyone who may send WhatsApp, **one narrow access
addition** was made:

- `GET /api/whatsapp-messages/amc-opportunities` and
  `POST /api/whatsapp-messages/amc-opportunities/lookup`
- require `WHATSAPP_SEND` (the permission the opt-out lookup already uses),
- read-only, and **always** filtered to the source employee on the server
  (the request cannot choose another owner),
- return a small projection (see `AmcOpportunityResponse`), not the Opportunity
  entity: no value, stage history, follow-ups or notes,
- `OPPORTUNITY_VIEW` scope and every other Opportunity endpoint are unchanged.

Anyone holding `WHATSAPP_SEND` can therefore see the name, phone, email, AMC
dates and products of the AMC Opportunities. If that is too wide, remove the
controller (`WhatsAppMessagesController`) or tighten the check in
`AmcOpportunityService.requireSender()`.

### Consent

Unchanged and applied to the CRM rows exactly as to spreadsheet rows: the
phone numbers (only the numbers) go to `/api/whatsapp-consent/lookup`.
**Opted-out, unsupported and unchecked numbers cannot be opened.** Numbers with
no consent record follow the existing existing-customer rule (shown as "No
consent on record"). Employees cannot change consent from this page.

## 2. Customer Feedback Survey

### How an employee uses it

Unchanged flow, minus typing the link: upload the customer list, choose
**Customer Feedback Survey**, and the **Survey URL** box is already filled with
the default link. Preview, edit, open.

Rule for which link a message uses:

1. the row's own survey link (a *Survey URL* column) - if the row has one,
2. otherwise the **Survey URL** box (prefilled from the default, editable).

With neither, the row cannot be opened ("Survey URL is missing"). A Google
Forms **editor** link (`.../forms/d/<id>/edit`) is refused in both places.
(Existing behaviour kept: other `http(s)` links in a spreadsheet column are
still accepted.)

### Configuration

| Variable | Meaning |
|---|---|
| `CRM_WHATSAPP_SURVEY_URL` | the form's **responder** link: `https://forms.gle/...` or `https://docs.google.com/forms/d/e/<id>/viewform` |

Not committed anywhere; set it in the backend environment and restart. An
unusable value (not https, not Google Forms, editor link) is reported on the
page as "configured link cannot be used" and is not offered to employees.
The page shows a hint when nothing is configured. No Google credentials are
stored or needed by the CRM.

### Creating the Google Form (manual - not done by the CRM)

The form must be created while signed in as **arvind@compactups.com** so that
account owns it and its responses.

1. forms.google.com > Blank form. Title: **Compact Systems - Customer Feedback**.
   Description: *Thank you for choosing Compact Systems. Your feedback helps us
   improve our products and service experience.*
2. Add these as **Multiple choice** (required) unless noted:
   1. Overall service satisfaction - Very satisfied / Satisfied / Neutral / Dissatisfied / Very dissatisfied
   2. Response time - Excellent / Good / Average / Poor
   3. Service engineer's professionalism - Excellent / Good / Average / Poor / Not applicable
   4. Was your complaint resolved satisfactorily? - Yes / Partially / No / Not applicable
   5. How likely are you to recommend Compact Systems? - Definitely / Probably / Not sure / Probably not
   6. Additional feedback or suggestions - **Paragraph**, *not* required
3. Settings > Responses: **Collect email addresses: Off**; **Limit to 1
   response: Off** (it forces a Google sign-in); **Restrict to users in
   compactups.com: Off** (customers are outside the company). If that switch is
   missing or locked, the Workspace admin has external form sharing disabled.
4. Responses tab > **Link to Sheets** so answers also land in a spreadsheet
   owned by the same account.
5. Send > Link (the chain icon) > copy the link (optionally *Shorten URL* for
   `forms.gle`). **Do not copy the address bar** - that is the editor link.
6. Open the link in a private window (not signed in to Google) and submit a
   test answer; delete the test row afterwards.
7. Set `CRM_WHATSAPP_SURVEY_URL` to that link.

Manager access: arvind@compactups.com owns the form; responses are on the
form's **Responses** tab and in the linked Sheet. To share, use Share on the
form/Sheet.

Ownership: a form created under another Google account can only be handed to
arvind@compactups.com if Google allows ownership transfer for that pair of
accounts; transfers from a personal Gmail account into a Workspace domain are
usually not permitted. The reliable route is to create the form signed in as
arvind@compactups.com (or have them make a copy: File > Make a copy keeps the
questions).

**No form has been created yet**, and no responder URL exists in this
repository or its tests (tests use `https://forms.gle/ExampleOnly1`, which is
not a real form).

## 3. Follow-up reminders from the CRM

The page has three tabs: *Upload a spreadsheet*, *AMC Reminders from CRM* and
**Follow-up Reminders from CRM**. The third one reminds people the CRM already
has a follow-up for (for example a customer who was sent a brochure and has not
replied) without any Excel file. As everywhere on this page the browser opens
`wa.me` with the text filled in; **nothing is sent by the CRM** and the page only
ever says "opened".

### How an employee uses it

1. WhatsApp Messages > **Follow-up Reminders from CRM**. The list is the
   Follow-ups page's data: **every follow-up you may see, all statuses**, most
   recent first, each with its real status. Narrow it with the **status** filter
   (*All statuses* by default, or Pending / Completed / Missed / Cancelled) and
   the **Due from / to** dates (inclusive days, DD/MM/YYYY); *Clear filters*
   goes back to everything. Filters only change what is shown, never the CRM.
   Only **pending** follow-ups with a phone number can be ticked; the others
   show why they cannot.
2. Search customer, contact, phone, follow-up (Opportunity title, activity type)
   or your notes; search and filters combine. A number matches however it was typed (`98765 43210`,
   `+91 98765-43210`). The list is paged (25 a page) and shows the real total.
   Tick rows, or *Select all shown* (the rows on the current page). At most 200
   follow-ups can be prepared at once.
3. **Prepare messages** re-reads exactly those follow-ups from the CRM, then each
   message and recipient is shown for review (the *Next* card and the table).
   Edit, skip or open each one. Opening is one chat per click; press Send in
   WhatsApp yourself.
4. Refresh, staleness, "opened" marks and edits work exactly as for AMC (section
   1, step 5): re-read at about 8 minutes while the page is visible, never opened
   from data older than 10 minutes, edits kept only for follow-ups whose data did
   not change, nothing opened or sent by a refresh.

### Where the data comes from (no second copy)

| Reminder field | CRM field |
|---|---|
| Customer / company | `Lead.companyName` (the follow-up's own lead, else its Opportunity's lead) |
| Mobile number | `Opportunity.contactPhone`; when the Opportunity has none (or the follow-up is on a Lead only), `Lead.phone` |
| Contact name `{{greeting}}` | paired with the number: the Opportunity's `contactPerson` when its phone is used, otherwise the Lead's `contactPerson` |
| Due | `FollowUp.scheduledDate` |
| Status | `FollowUp.status` |
| Follow-up | Opportunity title, else activity type |
| Your notes (shown, **never sent**) | `FollowUp.remarks` |

### How the message is made

The CRM has no customer-facing follow-up text: `FollowUp.remarks` is the
employee's own note ("send revised quote"), often not fit for a customer. So it
is shown in the list for context but **never copied into a message**, and the
Opportunity title (an internal label) is not used either. The message is this
editable template (Follow-up Reminder):

    {{greeting}}, I hope you're doing well.

    I'm following up on our previous interaction with Compact Systems. Please let us know if you have any questions or need any further information.

    Thank you.

- `{{greeting}}` is `Hello <contact name>`, or just `Hello` when the CRM has no name.
- Nothing else is stated: no brochure, call, quote, date or product interest.
  Review the wording before opening; every message can be edited, and the
  template can be changed for the session.

### Who may see which follow-ups (backend rules)

`GET /api/whatsapp-messages/followups` (`search`, `status`, `dueFrom`, `dueTo`,
`page`, `size`; no `status` = all) and `POST /api/whatsapp-messages/followups/lookup`
are read-only and **add no access**:

- the caller needs both `WHATSAPP_SEND` and `FOLLOWUP_VIEW` (403 otherwise);
- they see follow-ups inside the **narrower** of the two scopes (OWN / TEAM / ALL),
  resolved like the Follow-ups page (`AccessControlService.resolveExportEmployeeIds`).
  A follow-up belongs to its Opportunity's assignee, or its Lead's. So an
  EMPLOYEE sees their own, a MANAGER their team's, and nobody gets anything the
  Follow-ups page would hide;
- a lookup id that is deleted or out of scope comes back in `missingIds`
  without saying which;
- only the small `FollowUpReminderResponse` is returned (no entities);
- search, `status` and the due dates are all applied *on top of* the scope, so
  they cannot widen it; an unknown status or a bad date is a 400.

### Which follow-ups may be messaged

- Only **PENDING** follow-ups. COMPLETED, MISSED and CANCELLED are listed with
  their status but are ineligible (the server sets `eligible=false` and the
  reason): they are finished or abandoned work, so a "following up" message could
  be wrong or unwelcome. A follow-up completed after it was selected is blocked
  on the next read. Preparing or opening a message never changes a follow-up.
- A follow-up with no phone number is ineligible; a number that is not a valid
  Indian mobile (or `+country` number) is blocked with the same rule as a spreadsheet.
- **Opt-outs:** the existing opt-out lookup runs on every number (section 12 of
  BULK_WHATSAPP.md). Opted-out, unsupported and unchecked numbers cannot be opened.
- Several follow-ups for one contact are **not merged**: each is its own row with
  its Opportunity and due date. A warning appears when listed or selected
  follow-ups share a number, and identical messages to one number are flagged.

### Tests

- Backend: `WhatsAppMessagesFollowUpApiTest`
- Frontend: `WhatsAppMessagesFollowUps.test.jsx`

### Limitations

- Eligibility is PENDING only. If the business wants reminders for MISSED
  follow-ups (a customer who was never contacted), that is a small change in
  `FollowUpReminderService.toResponse`; completed and cancelled ones should stay blocked.
- Search and scope were tested on H2 (the test database); the phone-normalising
  `replace()` search and the scope queries have not been run against the live
  PostgreSQL data.

## Tests

- Backend: `WhatsAppMessagesAmcApiTest`, `SurveyUrlValidatorTest`
- Frontend: `WhatsAppMessagesCrm.test.jsx`, `amcSurvey.test.js`

## Known limitations

- Source employee name matching is exact (case-insensitive), not fuzzy.
- Batteries are not part of "AMC products".
- Survey recipients still come from an uploaded customer list; there is no CRM
  customer picker for the survey.
- Opening a chat twice opens it twice; as for spreadsheets, "opened" is
  remembered per number and text, and the CRM cannot know whether it was sent.
- Needs a real database to try with the real *hyd amc - support* data; automated
  tests use made-up employees and customers.
