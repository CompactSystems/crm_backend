# WhatsApp Messages: AMC reminders from the CRM, and the feedback survey link

Both features live on the **WhatsApp Messages** page (manual Click to Chat: the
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
