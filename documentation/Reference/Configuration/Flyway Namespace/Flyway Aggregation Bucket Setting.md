---
subtitle: flyway.aggregationBucket
---

{% include preview.html %}

{% include commandlineonly.html %}

## Description

The folder for per-environment reports. When a command runs across an [environment group](<Configuration/Flyway Namespace/Flyway Environment Group Setting>), each environment writes its report here as `<environment>.html` and `<environment>.json`. The [`aggregate`](<Commands/Aggregate>) command reads the JSON reports in this folder.

A run with [`environment`](<Configuration/Flyway Namespace/Flyway Environment Setting>) instead of a group ignores this setting and writes its report to [`reportFilename`](<Configuration/Flyway Namespace/Flyway Report Filename Setting>).

If this is a relative path, it will be resolved relative to your [working directory](<Command-line Parameters/Working Directory Parameter>).

## Type

String

## Default

`aggregation`

## Usage

### Command-line

```powershell
./flyway check -drift -environmentGroup=prod -aggregationBucket=reports/nightly
```

### TOML Configuration File

```toml
[flyway]
aggregationBucket = "reports/nightly"
```

### Environment Variable

```properties
flyway_aggregationBucket=reports/nightly
```

## Notes

- Flyway doesn't clear this folder. If you want `aggregate` to include only the reports from the latest run, start each run with an empty folder
- The default `aggregation` folder keeps per-environment reports out of the top level of your working directory. To make the reports easier to manage, set `aggregationBucket` to a location you choose rather than relying on the default
