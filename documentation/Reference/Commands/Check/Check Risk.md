---
subtitle: Check Risk
---

## Description

{% include enterprise.html %}

The `check -risk` command uses an AI model to assess the risk of your pending migrations. Each migration script is
assessed in turn, and every issue found is reported against the object it affects, with a risk level of `LOW`, `MEDIUM`
or `HIGH`.

To judge a script, the AI model can inspect a build database, which is migrated to the state immediately before the
script being assessed, and optionally a [risk metadata file](<Commands/Risk Metadata>) describing your target database, such as the approximate size
and usage of its tables, its objects and their dependencies.

The build database can be SQL Server or SQLite. For other databases the command still runs, but the AI model can't
inspect the schema, and Flyway logs a warning.

`check -risk` doesn't assess baseline migrations, because they recreate an existing schema rather than change it.
Baselines are still applied to the build database, so the migrations after them are assessed against the right schema.

The results are added to the [check report](<Commands/Check>) under the Risk tab.

The risk level is an aid to review and not a guarantee. The AI model can miss issues or report issues that aren't
there, so always review the migrations yourself.

This command is in **preview**, and its behavior may change in future releases.

See [AI-powered risk assessment](<Usage/AI-powered Risk Assessment>) for an overview of the feature, including what data
is sent to the AI model.

## Usage examples

### Assessing all pending migrations

```bash
flyway check -risk -buildEnvironment="build" -environment="production"
```

Every pending migration on the `production` environment is assessed. The `build` environment is used to inspect the
schema the scripts would run against. **The build database will be cleaned.**

### Using risk metadata from the target database

```bash
flyway check -risk -buildEnvironment="build" -environment="production" -check.riskMetadataFilename="artifacts/prod-metadata.json"
```

The file is created by the [`riskMetadata`](<Commands/Risk Metadata>) command. See
[AI-powered risk assessment](<Usage/AI-powered Risk Assessment>) for how the two commands work together.

If `check.riskMetadataFilename` is not set, `check -risk` reads the file named by `riskMetadata.filename`. If neither is
set, it reads the file named after the target environment, which is the file `riskMetadata` writes by default. For
example, with `-environment="production"` it reads `flyway-risk-metadata-production.json`. If that default file doesn't
exist, the assessment still runs, but without information about the target database. Any `/` or `\` in the environment
id is replaced with `-`, so for an environment called `eu/prod` it reads `flyway-risk-metadata-eu-prod.json`. If the
environment id contains other characters that aren't valid in a filename, set `riskMetadata.filename` explicitly.

If you set either filename yourself, the file must exist and contain valid JSON, otherwise the command fails.

### Assessing specific migrations

```bash
flyway check -risk -buildEnvironment="build" -environment="production" -check.riskMigrations="3,5"
```

Only migrations 3 and 5 are assessed. The migrations before them, whether pending or already applied, are still applied
to the build database, so each script is assessed against the correct schema. Migrations already applied to the target
can be assessed this way too. An id that doesn't match a migration fails the command.

### Limiting AI model usage

```bash
flyway check -risk -buildEnvironment="build" -environment="production" -check.maxTotalTokenUsage=1M -check.maxScriptTokenUsage=100k
```

The assessment stops once total usage passes 1 million tokens. A script that uses more than 100 thousand tokens is skipped.

The usage Flyway counts can differ from what your provider bills. See [Token limits](#token-limits).

### Configuring the AI model

The AI model is configured in the `aiModel` namespace:

```toml
[aiModel]
provider = "anthropic"

[aiModel.anthropic]
apiKey = "${env.ANTHROPIC_API_KEY}"
model = "<model name>"
```

## Parameters

### Required

| Parameter                                                                                                            | Namespace         | Description                                                                                         |
|----------------------------------------------------------------------------------------------------------------------|-------------------|-----------------------------------------------------------------------------------------------------|
| [`buildEnvironment`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Build Environment Setting>) | check             | Environment for the build database. **This database will be cleaned!**                              |
| `provider`                                                                                                           | aiModel           | The AI model provider. Currently only `anthropic` is supported. The command fails if it is not set. |

### Optional

| Parameter                                                                                                      | Namespace         | Description                                                                                                                                                                                               |
|----------------------------------------------------------------------------------------------------------------|-------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `riskMigrations`                                                                                               | check             | A comma-separated list of migration ids (migration versions or repeatable descriptions) to assess for risk. Defaults to all pending migrations. An id that doesn't match a migration fails the command.   |
| `riskMetadataFilename`                                                                                         | check             | The risk metadata file to read information about the target database from, such as table sizes and usage. A relative path is resolved against the working directory. Defaults to `riskMetadata.filename`, otherwise `flyway-risk-metadata-<environment>.json`. |
| `riskLargeTableRows`                                                                                           | check             | The number of rows from which a table is treated as large. Defaults to `1M`. See [Large tables](#large-tables).                                                                                           |
| `maxTotalTokenUsage`                                                                                           | check             | The maximum number of tokens the assessment can use across all scripts. Defaults to unlimited. See [Token limits](#token-limits).                                                                         |
| `maxScriptTokenUsage`                                                                                          | check             | The maximum number of tokens the assessment can use on a single script. Defaults to unlimited. See [Token limits](#token-limits).                                                                         |
| [`buildUrl`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Build Url Setting>)           | check             | URL for the build database, when defining the build environment inline.                                                                                                                                   |
| [`buildUser`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Build User Setting>)         | check             | Username for the build database.                                                                                                                                                                          |
| [`buildPassword`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Build Password Setting>) | check             | Password for the build database.                                                                                                                                                                          |
| [`environment`](<Configuration/Flyway Namespace/Flyway Environment Setting>)                                   | (root)            | The target environment id. Its pending migrations are the ones assessed.                                                                                                                                  |
| [`reportFilename`](<Configuration/Flyway Namespace/Flyway Report Filename Setting>)                            | (root)            | The output path of the generated report.                                                                                                                                                                  |
| [`workingDirectory`](<Command-line Parameters/Working Directory Parameter>)                                    | (root)            | The directory to consider the current working directory. All relative paths will be considered relative to this.                                                                                          |
| [{environment parameters}](<Configuration/Environments Namespace>)                                             | (root)            | Environment configuration for the target and build environments.                                                                                                                                          |

### Anthropic settings

These settings are in the `aiModel.anthropic` namespace, and are used when `aiModel.provider` is `anthropic`.

| Parameter                     | Required | Description                                                                                                                                              |
|-------------------------------|----------|----------------------------------------------------------------------------------------------------------------------------------------------------------|
| `apiKey`                      | Yes      | The API key used to authenticate with the provider.                                                                                                      |
| `model`                       | Yes      | The name of the AI model to use, as the provider names it.                                                                                               |
| `baseUrl`                     | No       | The base URL of the provider's API.                                                                                                                      |
| `maxRetries`                  | No       | The number of times a failed request to the provider is retried. Defaults to `3`.                                                                        |
| `timeoutSeconds`              | No       | The number of seconds to wait for a response from the provider. Defaults to `60`.                                                                        |
| `catalogTimeoutSeconds`       | No       | The number of seconds to wait when looking up the model's context window from the provider. Defaults to `60`.                                            |
| `contextWindowTokens`         | No       | The size of the model's context window in tokens. If not set, Flyway looks it up from the provider and falls back to `200000` if it can't.               |
| `maxOutputTokens`             | No       | The maximum number of tokens in each response from the model. Defaults to `8192`.                                                                        |
| `cachingEnabled`              | No       | Whether to cache the system prompt, tools and conversation with the provider, to reduce cost and latency. Defaults to `true`.                            |
| `temperature`, `topP`, `topK` | No       | Sampling parameters passed to the model. `temperature` and `topP` must be between 0 and 1, and `topK` at least 1. Provider defaults are used when unset. |

The size of the context window limits how large a script can be assessed. A script estimated to need more than about
30% of the model's context window is skipped, so use a model with a larger context window if your scripts are large.

### Token limits

`maxTotalTokenUsage` and `maxScriptTokenUsage` take a whole number, optionally followed by `k` or `M`, for example
`10000`, `100k` or `1M`. `0` means unlimited.

The limits are checked as the assessment runs, so the final total can be higher than the limit. A script is skipped once
it passes `maxScriptTokenUsage`, and the run stops once it passes `maxTotalTokenUsage`. See [Risk levels](#risk-levels)
for what that means for the results.

When the model provider supports caching, the token limits include tokens written to the cache but exclude tokens read
from it. Cached tokens still count towards the model's context window. Cached reads are usually billed at a lower rate
than other input, so the usage Flyway counts can differ from your provider's bill. Set `cachingEnabled` to `false` in
the [model settings](#configuring-the-ai-model) to turn caching off.

### Large tables

Tables with at least `check.riskLargeTableRows` rows are treated as large, which raises the risk of changes that lock or
rewrite them, such as building an index. Row counts in the risk metadata are ranges, so a table counts as large if it
could have that many rows. A table whose size isn't known is assumed to be large. The setting takes the same formats as
the [token limits](#token-limits), with a minimum of 1.

### Other settings

See [Command-line Parameters](<Command-line Parameters>) for the universal commandline parameters.

Settings from the following sections of the [Flyway namespace](<Configuration/Flyway Namespace>) can also be set:

* Migration location and naming settings
* Migration reading settings
* Migration execution settings
* Flyway schema history settings
* Placeholders
* Settings in database-specific namespaces
* Settings in secrets management namespaces

## Risk levels

Each issue is given a risk level by the AI model, judged against the criteria below:

| Level    | Meaning                                                                                                                                                                     |
|----------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `HIGH`   | Could lose data or cause downtime, or exposes sensitive data. For example, dropping a table that holds data, or deleting rows without a precise limit.                      |
| `MEDIUM` | Could block other work or fail on some data, but loses nothing. For example, building an index on a large table, or changing a view in a way that breaks code that uses it. |
| `LOW`    | Unlikely to lose data or block other work. For example, creating a new table, or building an index on a small table.                                                        |

The level of a script is the highest level of its issues, and the overall level of the run is the highest level of its
scripts. If a script was skipped (see below), the run has no overall level.

Each issue also has a type, which the report shows by its name. The `type` field in the JSON output uses the JSON value.

| Name             | JSON value         | Description                                                                   |
|------------------|--------------------|-------------------------------------------------------------------------------|
| Data loss        | `DATA_LOSS`        | The change deletes, drops, truncates or overwrites data.                      |
| Performance      | `PERFORMANCE`      | The change is likely to slow down queries, locks or deployments.              |
| Sensitive data   | `SENSITIVE_DATA`   | The change reads, edits or exposes sensitive data.                            |
| Data volume      | `DATA_VOLUME`      | The change will cause a lot of data changes immediately.                      |
| Permissions      | `PERMISSIONS`      | The change introduces or affects permissions in some way.                     |
| Security         | `SECURITY`         | The change has code which looks insecure, or changes security related fields. |
| High-risk object | `HIGH_RISK_OBJECT` | The change edits an object identified as high risk.                           |
| Dependencies     | `DEPENDENCIES`     | The change breaks or affects other objects which depend on it.                |
| Other            | `OTHER`            | Any risk which does not fit the types above.                                  |

A script is skipped, and reported as not assessed with the reason, if it is too large for the model, exceeds
`maxScriptTokenUsage`, or a tool the model calls fails. The remaining scripts are still assessed.

Any other failure stops the run, including exceeding `maxTotalTokenUsage` and errors from the AI model provider such as
authentication or network failures. Scripts assessed before the failure are still reported, the scripts after it are not
assessed, and the result carries the error. The overall level of a stopped run, if it has one, covers only the scripts
assessed before the failure.

`check -risk` does not currently fail the command based on the risk level it finds.

## JSON output format

```json
{
  "htmlReport": "report.html",
  "jsonReport": "report.json",
  "schemaVersion": 1,
  "individualResults": [
    {
      "level": "HIGH",
      "scriptResults": [
        {
          "scriptIdentifier": "V2__drop_legacy_column.sql",
          "level": "HIGH",
          "issues": [
            {
              "severity": "HIGH",
              "type": "DATA_LOSS",
              "schemaName": "dbo",
              "objectName": "Invoice",
              "reason": "Drops the Notes column, which holds data."
            }
          ],
          "remarks": [],
          "summary": "Drops a column that contains data.",
          "error": null,
          "toolUsage": { "getObjectDefinition": 2 },
          "tokenUsage": { "inputTokens": 5210, "outputTokens": 380 }
        }
      ],
      "toolDisplayNames": { "getObjectDefinition": "Get object definition" },
      "tokenUsage": { "inputTokens": 5210, "outputTokens": 380 },
      "timestamp": "2026-12-08T09:14:03Z",
      "operation": "risk"
    }
  ]
}
```

`toolUsage` is keyed by tool id, and `toolDisplayNames` maps each tool used to the name shown in the report. If the run
fails, `exception` contains the error message.

The tools the AI model can call fall into three groups:

- Tools that query the risk metadata file, for example to describe a table in the target database.
- Tools that run predefined queries against the build database, for example to get an object's definition or list the
  objects that depend on it.
- Tools that record the findings of the assessment, such as submitting an issue or remark.

## Error codes

This command can produce the following error codes:

- [Generic error codes](<Exit codes and error codes/General error codes>)
- [Check error codes](<Exit codes and error codes/Check error codes>)
