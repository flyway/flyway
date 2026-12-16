---
subtitle: Aggregate
---

{% include enterprise.html %}

{% include preview.html %}

{% include commandlineonly.html %}

## Description

The `aggregate` command combines the reports of several environments into one report, so you can compare their results across environments.

`aggregate` is designed for environments that share the same schema, such as one database per region or customer. It also runs on reports from unrelated databases, such as a mix of PostgreSQL, Oracle and Snowflake databases, but their results rarely match, so the aggregated report has little to compare.

It reads every `.json` report in the [aggregation bucket](<Configuration/Flyway Namespace/Flyway Aggregation Bucket Setting>), which is where each environment writes its report when a command runs across an [environment group](<Configuration/Flyway Namespace/Flyway Environment Group Setting>). Files in subfolders aren't read.

If the bucket has no reports that `aggregate` can combine, it logs a warning and writes no report.

## Usage examples

### Checking a group for drift and aggregating

```bash
flyway check -drift -environmentGroup=prod aggregate
```

`check -drift` writes one report per environment to the aggregation bucket, then `aggregate` runs once and combines them.

### Aggregating reports from several runs

When environment groups are checked in separate runs, point every run at one shared folder, then aggregate when they have all finished:

```bash
flyway check -drift -environmentGroup=europe -aggregationBucket=//fileserver/flyway/nightly
flyway check -drift -environmentGroup=americas -aggregationBucket=//fileserver/flyway/nightly
flyway aggregate -aggregationBucket=//fileserver/flyway/nightly
```

## Parameters

### Optional

| Parameter                                                                                    | Namespace | Description                                                                                                      |
|----------------------------------------------------------------------------------------------|-----------|------------------------------------------------------------------------------------------------------------------|
| [`aggregationBucket`](<Configuration/Flyway Namespace/Flyway Aggregation Bucket Setting>)    | (root)    | The folder containing the reports to aggregate. Defaults to `aggregation`.                                       |
| [`reportFilename`](<Configuration/Flyway Namespace/Flyway Report Filename Setting>)          | (root)    | The output path of the aggregated report.                                                                        |
| [`workingDirectory`](<Command-line Parameters/Working Directory Parameter>)                  | (root)    | The directory to consider the current working directory. All relative paths will be considered relative to this. |

## Notes

- Flyway doesn't clear the aggregation bucket between runs. If you want `aggregate` to include only the reports from the latest run, delete reports from earlier runs before you start, or use a new folder for each run
- `aggregate` replaces any existing report at `reportFilename`, instead of merging its results into it as other commands do
- `aggregate` reads every report in the aggregation bucket, whatever wrote it. If a single-environment run's [`reportFilename`](<Configuration/Flyway Namespace/Flyway Report Filename Setting>) points into the bucket, `aggregate` includes that report too. `aggregate` then writes its own report to the same `reportFilename`, replacing that report. To avoid confusion, keep `reportFilename` outside the aggregation bucket unless this is what you intend
- `aggregate` runs once, without an environment, even when an environment or environment group is set
- `aggregate` doesn't connect to any database
