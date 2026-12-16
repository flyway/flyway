---
subtitle: Risk Metadata
---

## Description

{% include enterprise.html %}

The `riskMetadata` command connects to an environment, reads catalog metadata only (never table data) and writes a
versioned JSON file describing the tables in the database. On SQL Server this covers every user schema, and on SQLite the
configured `schemas`. The file holds information that helps judge the impact of a change, for example approximate table
sizes, index usage, routine statistics and dependencies. It isn't limited to these, and what is collected depends on
the database type. See [File format](#file-format) for the full detail.

[`check -risk`](<Commands/Check/Check Risk>) reads this file to judge the impact of a migration on a real target
database, such as production, without needing access to it. See
[AI-powered risk assessment](<Usage/AI-powered Risk Assessment>) for how the two commands fit together.

This command is in **preview**, and its behavior and the file format may change in future releases.

## Usage examples

### Collecting metadata from an environment

```bash
flyway riskMetadata -environment="production" -riskMetadata.filename="artifacts/prod-metadata.json"
```

The command reads the system catalogs of the `production` environment, and writes the
result to `artifacts/prod-metadata.json`. Relative paths are resolved against the working directory.

### Collecting metadata with the default filename

```bash
flyway riskMetadata -environment="production"
```

The file is named after the environment and written to the working directory, in this case
`flyway-risk-metadata-production.json`. With no environment set, the file is `flyway-risk-metadata-default.json`.
Any `/` or `\` in the environment id is replaced with `-`, so an environment called `eu/prod` writes
`flyway-risk-metadata-eu-prod.json`. If the environment id contains other characters that aren't valid in a filename,
set `riskMetadata.filename` explicitly.

`check -risk` looks for the file named after its own target environment by default, so
`flyway check -risk -environment="production"` reads this file.

## Handle the file with care

- Treat everything in the file as visible to the AI model. It lists the **names of objects in the database it was
  collected from**, for example schemas, tables, columns and indexes, along with usage patterns such as when an index was
  last read. For a production environment this can be sensitive. Only counts, sizes and durations are reduced to
  approximate ranges.
- On SQL Server it names objects in **every user schema**, so setting `schemas` doesn't limit what the AI model can see.
- It is **overwritten on every run**.
- It is written to the **working directory by default**, so it is easy to commit by accident. Set
  `riskMetadata.filename` to a path outside your repository, or ignore the file in version control.
  `flyway-risk-metadata-*.json` covers every environment.
- It is created readable and writable by its owner only. Keep it that way where the platform supports it.

## Supported databases

| Database   | Notes                                                                                                                                                                              |
|------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| SQL Server | Microsoft-shipped and external tables are not listed. Also collects index sizes, index usage, routine execution statistics, columns, foreign keys, triggers and dependent objects. |
| SQLite     | Requires SQLite 3.37 or later. Index sizes and routine statistics are not collected. See [SQLite](#sqlite).                                                                        |

### SQLite

Schemas are attached databases such as `main` and `temp`. Row counts come from `ANALYZE` statistics, so `rows` is omitted
for tables in a database that has never been analyzed, and for empty tables.

## Parameters

### Optional

| Parameter                                                                    | Namespace    | Description                                                                                                                                                               |
|------------------------------------------------------------------------------|--------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `filename`                                                                   | riskMetadata | The file the metadata is written to. Relative paths resolve against the working directory. The file is overwritten on every run. Defaults to `flyway-risk-metadata-<environment>.json`, for example `flyway-risk-metadata-production.json`. |
| `queryTimeout`                                                               | riskMetadata | The maximum number of seconds each catalog query may run before the command fails. Must be greater than 0. Defaults to `30`.                                              |
| [`environment`](<Configuration/Flyway Namespace/Flyway Environment Setting>) | (root)       | The environment to collect metadata from.                                                                                                                                 |
| [`workingDirectory`](<Command-line Parameters/Working Directory Parameter>)  | (root)       | The directory to consider the current working directory. All relative paths will be considered relative to this.                                                          |
| [{environment parameters}](<Configuration/Environments Namespace>)           | (root)       | Environment configuration for the environment to collect metadata from, including the `schemas` to describe on SQLite.                                                    |

`queryTimeout` applies to each catalog query separately and the command runs several, so a run can take several times as
long.

Universal commandline parameters are listed [here](<Command-line Parameters>).

Settings from the following sections of the [Flyway namespace](<Configuration/Flyway Namespace>) can be specified in
relation to database connections:

* General settings
* Settings in database-specific namespaces
* Settings in secrets management namespaces

This command does not read migrations.

## Permissions

The login used needs to be able to read the system catalogs. Some information needs extra permissions, and is reported as
unavailable in the file, rather than failing the command, when they are missing:

| Information                                  | SQL Server permission required                                                                                                                         |
|----------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------|
| Routine execution and index usage statistics | `VIEW SERVER PERFORMANCE STATE` on SQL Server 2022 and later, `VIEW SERVER STATE` on earlier versions, and `VIEW DATABASE STATE` on Azure SQL Database |
| Objects that use each table                  | `VIEW DEFINITION` on the database                                                                                                                      |

Objects the login cannot see are not listed.

## File format

Counts, sizes and durations in the file are approximate ranges rather than exact values, so the file doesn't reveal the
precise size of your data. While this command is in preview we are aiming to only add fields, so readers can ignore unknown fields for forward
compatibility, but this is not a guarantee.

```json
{
  "formatVersion": 1,
  "flywayVersion": "13.13.0",
  "collectedAt": "2026-10-28T09:14:03Z",
  "databaseType": "SQLServer",
  "serverVersion": "16.4",
  "schemas": ["sales"],
  "coverage": [
    { "schema": "sales", "found": true, "tables": 1 }
  ],
  "objects": [
    {
      "objectType": "table",
      "schema": "sales",
      "name": "invoice",
      "rows": "1M-10M",
      "dataSize": "1GB-10GB"
    },
    {
      "objectType": "index",
      "schema": "sales",
      "table": "invoice",
      "name": "invoice_pk",
      "size": "100MB-1GB",
      "clustered": true,
      "reads": "10K-100K",
      "writes": "1K-10K"
    },
    {
      "objectType": "procedure",
      "schema": "sales",
      "name": "close_period",
      "calls": "100-1K",
      "averageDuration": "1s-1min"
    }
  ]
}
```

The example is abbreviated. On SQL Server the file also contains database-wide settings in `database` (for example
`recoveryModel` and `compatibilityLevel`), the `routineStatistics` and `indexUsage` sections, and tables carry their
columns, triggers, foreign keys, partitions and the views and routines that depend on them.

| Field               | Meaning                                                                                                   |
|---------------------|-----------------------------------------------------------------------------------------------------------|
| `collectedAt`       | When the metadata was collected. `check -risk` tells the AI model how old the metadata is.                |
| `schemas`           | The schemas described. On SQLite, as configured and not as the database resolved them.                    |
| `coverage`          | What the database returned for each of those schemas.                                                     |
| `objects`           | One entry per table, index and routine found, in that order. Objects the login cannot see are not listed. |
| `routineStatistics` | Where routine execution statistics came from, or why there are none.                                      |
| `indexUsage`        | Where index usage statistics came from, or why there are none.                                            |
| `dependants`        | Present only when the objects that use each table could not be read. See below.                           |

`dependants` is present only when the objects that use each table could not be read. Its `unavailable` field gives the
reason, for example `requires VIEW DEFINITION`. Tables then have no `referencedBy`, so a table without it doesn't
necessarily have no dependents.

### Checking `coverage`

If a table you expect is missing from `objects`, check `coverage` before concluding that the table doesn't exist.
`coverage` records what the database returned for each schema. On SQL Server every user schema is described, so
`found` is always `true` and only `tables` can reveal a gap. On SQLite the command succeeds when a configured schema is
misspelled, so `found` matters too:

- `found: false` means the database has no schema with that name, or the login cannot see it. Check the spelling and case.
  The command also logs a warning. This can only happen on SQLite.
- `found: true` with `tables: 0` means the schema returned no tables. It may be empty, or the login may lack permission
  to see its tables. The command also logs a warning.
- `resolvedSchema` is present when the database resolved the configured name to a different one, for example when a
  case-insensitive collation matches `SALES` to `sales`. Table entries in `objects` use the resolved name.

### Buckets

| Used by                                | Labels                                                                                                              |
|----------------------------------------|---------------------------------------------------------------------------------------------------------------------|
| `rows`, `calls`, `averageLogicalReads` | `0`, `1-10`, `10-100`, `100-1K`, `1K-10K`, `10K-100K`, `100K-1M`, `1M-10M`, `10M-100M`, `100M-1B`, `1B+`            |
| `size`, `dataSize`, `lobSize`          | `<1MB`, `1MB-10MB`, `10MB-100MB`, `100MB-1GB`, `1GB-10GB`, `10GB-100GB`, `100GB-1TB`, `1TB+`. Units are 1024-based. |
| `averageDuration`, `averageCpuTime`    | `<1s`, `1s-1min`, `1min-1h`, `1h+`                                                                                  |

The boundary values may fall in either neighboring bucket.

## Output

With `-outputType=json`, the result contains the absolute path of the file written (`filename`) and the number of
objects it lists (`objectCount`).

## Error codes

This command can produce the following error codes:

- [Generic error codes](<Exit codes and error codes/General error codes>)
