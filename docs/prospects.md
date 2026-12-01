# Prospects / Enrichment

Enriched contacts (Apollo, Prospeo or any other source) kept until they become
Leads. **ADMIN only**: `/api/prospects/**` is restricted in `SecurityConfig` and
`ProspectController` carries `@PreAuthorize("hasRole('ADMIN')")`.

Prospects are **not** connected to follow-ups. "Next action" is free text.

## Release notes

- Migration `V22__prospects.sql` adds four tables. It changes no existing table.
- **There is no `V21` in this release, on purpose.** The number was taken by
  other, unreleased work (complaint notifications) that Prospects does not use.
  Flyway accepts the gap.
- **That other migration must be renumbered above the highest released version
  (`V23` or later) before it is ever committed or deployed**, together with the
  test that loads it by file name. Once a database has applied `V22`, a new
  `V21` makes the application fail to start ("Detected resolved migration not
  applied to database: 21"). Do not enable Flyway `outOfOrder` to get around it.
- The same applies to a developer database: one that ran this release cannot
  then start a working copy that still contains the old `V21` file.
- `ReadableExportPostgresTest` and `StageRetirementPostgresTest` expect `"22"`.
- After rolling the application back to a version without Prospects, it starts,
  but its readable export refuses to run because it does not know these tables.
  The `.dump` backup is not affected.
- Release the backend before, or with, the frontend.
- No new environment variables. Multipart upload settings are unchanged.

## Import

`.xlsx` or `.csv`: at most 5 MB, 5,000 data rows and 200 columns per sheet, 10
sheets. A workbook may unpack to at most 60 MB. The file type is checked from
its content. The file is sent as base64 inside the JSON request and is not
stored.

Steps: analyze, then preview (neither writes anything), then confirm. Confirm
sends the same file again and is refused if the file, sheet, mapping or source
differ from the preview. A file imported before needs an explicit
acknowledgement.

Column headings of Apollo, Prospeo and common generic names are proposed
automatically; every mapping can be changed. Unmapped columns are kept with the
prospect (up to about 10,000 characters). A second sheet with company details
can be joined by exact company name, or by website domain when the name finds
nothing. It fills blank company fields only; conflicting company rows are not
attached.

A row needs a name, and a company, a valid email or a LinkedIn profile. A row
with a malformed email is rejected. An unusable secondary email or phone number
is not stored as a contact detail (the original text is kept with the source
data).

### Duplicates (`ProspectMatcher`)

Compared with earlier rows of the file, prospects, leads, customers and
opportunity contacts.

| Result | Rule |
|---|---|
| Confirmed (always skipped) | Same LinkedIn profile and compatible name; same primary email and compatible name (unless the LinkedIn profiles differ); two prospect rows without email or LinkedIn identical in name, company, job title and phone |
| Possible (skipped unless ticked) | Same LinkedIn or email with a different name; secondary-email match; same name and company; same direct or mobile phone |

A company phone never matches a person. There is no merge and nothing existing is
overwritten. Leads have no LinkedIn field. Lead, customer and opportunity phone
numbers are matched on the 10 stored digits.

### Failure and concurrency

Each row is saved in its own transaction, so a failed row does not undo the
others; the batch report lists every row that was not created. While saving a
row, the import locks the "stripes" (`prospect_identity_locks`) that the row's
email, LinkedIn, phone and name+company hash to, and checks the prospects again.
If the server stops during an import, the batch stays `IN_PROGRESS`; importing
the file again skips what was already created.

## Conversion

`GET /api/prospects/{id}/conversion-draft` creates nothing.
`POST /api/prospects/{id}/convert` takes the ordinary `LeadRequest` and, in one
transaction with the prospect row locked, calls `LeadService.createLead` and
marks the prospect converted. A repeat returns the existing Lead.

Changing a prospect's email clears the old email status unless the same edit sets
a new one. A prospect can be unassigned (`"unassign": true`).

A converted prospect accepts notes only. Deleting its Lead still works; the
prospect stays converted (`converted_at`) with an empty Lead link.

## API

| Method and path (under `/api/prospects`) | Purpose |
|---|---|
| `GET /` | List (search, filters, sort, page) |
| `GET /{id}`, `PUT /{id}` | Details; partial edit with `version` |
| `POST /{id}/activities` | Note or outreach |
| `POST /bulk-assign` | Assign up to 1,000 selected prospects |
| `GET /summary`, `GET /filter-options` | Counts; filter values |
| `GET`/`POST /export` | XLSX (or `format=csv`), up to 20,000 rows |
| `POST /import/analyze`, `/import/preview`, `/import/confirm` | Import |
| `GET /import-batches`, `GET /import-batches/{id}` | History and reports |
| `GET /{id}/conversion-draft`, `POST /{id}/convert` | Conversion |

## Known gap

Two records at one company whose names differ by a middle name ("Asha Rao" and
"Asha K Rao") are not compared unless an email, LinkedIn profile or phone also
links them.

## Not included

Adding a single prospect by hand, deleting or archiving prospects, merging
records, and linking public enquiry-form submissions to prospects.
