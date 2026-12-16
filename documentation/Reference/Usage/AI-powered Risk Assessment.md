---
subtitle: AI-powered Risk Assessment
---

{% include enterprise.html %}

## What it is

AI-powered risk assessment uses an AI model to assess your pending migrations before you deploy them, and reports which scripts could cause
problems on your target database, such as losing data, locking a large table or breaking dependent objects.

It is built from two commands:

| Command                                                  | What it does                                                                                                        |
|----------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------|
| [`riskMetadata`](<Commands/Risk Metadata>)               | Collects metadata about your target database, such as approximate table sizes, index usage and dependencies, into a JSON file.         |
| [`check -risk`](<Commands/Check/Check Risk>)             | Has an AI model assess each pending migration and produces a report of the risks found.                             |

`check -risk` works without the metadata file, using only the scripts and a build database. The metadata file is what lets
it take the size and usage of your real database into account. For example, an index build on a table with
millions of rows is a bigger risk than the same build on an empty table.

This feature is in **preview** and under active development. The commands' parameters, output and behavior may change in
future releases.

## How it works

1. `riskMetadata` reads the system catalogs of your target environment, never table data, and writes the metadata file.
   It records, for example, table sizes, index usage and dependencies. Counts and sizes are recorded as approximate ranges,
   such as `1M-10M` rows.
2. `check -risk` works out which migrations are pending on the target environment. For each one to be assessed, Flyway
   prepares the build database by applying every migration before it, whether pending or already applied, so the build
   database is in the state the script would run against.
   Baseline migrations are applied to the build database but not assessed, because they recreate an existing schema
   rather than change it.
3. The AI model assesses the script. It can query the schema of the build database and look up tables and objects in the
   metadata file. It records each issue it finds against the object it affects, with a risk level of `LOW`, `MEDIUM` or
   `HIGH` and the reason.
4. The results are written to the check report, under the Risk tab, and to the JSON output.

## Prerequisites

- Flyway Enterprise, [licensed and authenticated](https://documentation.red-gate.com/fd/licensing-164167730.html).
- An account and API key with a supported AI model provider. Currently only Anthropic is supported.
- A **build environment**: a database that Flyway can clean and migrate freely. **It will be cleaned.** Don't point it at a
  database you want to keep.
- Optionally, a login on the target database that can read its system catalogs, to collect risk metadata. See
  [permissions](<Commands/Risk Metadata#permissions>).

Supported databases are SQL Server and SQLite. Risk metadata and the build database tools are available for these
databases only. For other databases `check -risk` still runs, but the AI model can't inspect the build database schema.

## Getting started

### 1. Configure the AI model

Add the AI model to your configuration. To keep the API key out of the file, set it with an
[environment variable resolver](<Configuration/Environments Namespace/Environment Resolvers Namespace/Environment Variable Resolver>)
or another [resolver](<Configuration/Environments Namespace/Environment Resolvers Namespace>):

```toml
[aiModel]
provider = "anthropic"

[aiModel.anthropic]
apiKey = "${env.ANTHROPIC_API_KEY}"
model = "<model name>"
```

See [`check -risk`](<Commands/Check/Check Risk>) for every AI model setting.

### 2. Collect risk metadata from your target database (optional)

```bash
flyway riskMetadata -environment="production" -riskMetadata.filename="artifacts/prod-metadata.json"
```

Run this when no migration is in progress, and refresh it periodically so that what it records, such as table sizes, stays close to
reality. The file records when it was collected, and the AI model is told how old it is.

Treat any information in the file as visible to the AI model. It lists the names of objects in the database it was
collected from, such as tables and columns, along with approximate sizes and usage patterns, but not the data itself.
See [Handle the file with care](<Commands/Risk Metadata#handle-the-file-with-care>).

### 3. Assess your pending migrations

```bash
flyway check -risk -buildEnvironment="build" -environment="production" -check.riskMetadataFilename="artifacts/prod-metadata.json"
```

Open the generated report and go to the Risk tab. Scripts are listed with their risk level and issues, along with a
summary of the run.

To produce a single report with other checks, combine the flags:

```bash
flyway check -risk -code -dryrun -buildEnvironment="build" -environment="production"
```

## What data is sent to the AI model

The AI model runs on the provider you configure, so what you send is subject to that provider's terms. When assessing a
script, Flyway sends:

- The **text of the migration scripts** being assessed.
- **Schema information** the model asks for from the build database. This includes the SQL definitions of objects, such as
  the full text of views, procedures, functions and triggers, and for tables their columns, defaults, constraints and
  indexes. It also includes the objects that depend on a given object. Anything in those definitions, such as comments or
  literal values in a default or check constraint, is sent. The build database is queried for its schema, not its data.
  Only the build database is accessible to the model; it can't connect to your target environment.
- **Risk metadata** the model asks for from the metadata file, if there is one. Treat any information in the file as
  visible to the model. For a table it asks about, this can include, for example, its approximate row count and size,
  its indexes and the objects that use it. It is also told when the metadata was collected and the database server
  version.

Don't put anything you don't want sent to the provider in your migration scripts, in the build database's schema, or in
your risk metadata.
Use [`maxTotalTokenUsage` and `maxScriptTokenUsage`](<Commands/Check/Check Risk#token-limits>) to limit how much a run can
use, as every run costs tokens with your provider.

## Understanding the results

Each script gets the level of its most serious issue, and the run gets the level of its most serious script. A script
with no issues is rated `LOW`. Issues are typed, for example `DATA_LOSS`, `PERFORMANCE` or `DEPENDENCIES`, so you can see
at a glance what kind of risk is involved. See [Risk levels](<Commands/Check/Check Risk#risk-levels>) for what each level
means.

The report also records what the model used to reach its conclusion: how many tokens each script used and which tools,
such as inspecting a table, it called.

### Limitations

- The AI model can miss real risks and flag things that aren't a problem. Use the report to focus human review, not to replace it.
- `check -risk` reports risk but does not currently fail the command based on the level found, so it can't on its own stop
  a pipeline.
- Results can differ between runs of the same migrations, because AI model output is non-deterministic.
- Without risk metadata the model can't tell how large your tables are, so it can't weigh the size of the data a script touches.
- Metadata is only as current as the file. For example, a table that has grown since it was collected can be larger than the
  file says.
- A script that can't be assessed, such as one that is too large for the model or exceeds `maxScriptTokenUsage`, is skipped
  and reported as not assessed rather than as low risk. If any script is skipped, the run has no overall risk level.
- Other failures, such as exceeding `maxTotalTokenUsage` or an error from the AI model provider, stop the run, so the
  scripts after the failure are not assessed. The overall risk level of a stopped run, if it has one, covers only the
  scripts assessed before the failure.

## Related

- [`riskMetadata`](<Commands/Risk Metadata>)
- [`check -risk`](<Commands/Check/Check Risk>)
- [`check`](<Commands/Check>)
