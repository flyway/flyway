---
subtitle: flyway.environmentGroup
---

{% include preview.html %}

{% include commandlineonly.html %}

## Description

The name of the [environment group](<Configuration/Environment Groups Namespace>) to run commands against. Flyway runs each command against every environment in the group.

In a group run, each environment writes its report to the [aggregation bucket](<Configuration/Flyway Namespace/Flyway Aggregation Bucket Setting>). To combine the reports into one, use the [`aggregate`](<Commands/Aggregate>) command.

`environmentGroup` can't be set together with [`environment`](<Configuration/Flyway Namespace/Flyway Environment Setting>). Set one or the other.

Flyway always has an environment named `default`, which it uses when you don't set `environment`. Using an environment setting without naming an environment, such as `-url` or `-connectRetries`, is the same as configuring `default` and using it. That counts as setting an environment, so it can't be used with `environmentGroup` and fails with `Both environment 'default' and environment group 'prod' are set`.

## Type

String

## Default

None

## Usage

### Command-line

```powershell
./flyway check -drift -environmentGroup=prod
```

### TOML Configuration File

```toml
[environments.london]
url = "jdbc:sqlserver://london.example.com;databaseName=sales"
environmentGroups = ["prod"]

[environments.paris]
url = "jdbc:sqlserver://paris.example.com;databaseName=sales"
environmentGroups = ["prod"]

[flyway]
environmentGroup = "prod"
```

### Environment Variable

```properties
flyway_environmentGroup=prod
```

## Notes

Each command's page says whether it runs across an environment group. A command whose page doesn't mention environment groups falls into one of these two categories:

- **Environment-based commands**, such as [`clean`](<Commands/Clean>) or [`prepare`](<Commands/Prepare>), fail with an error
- **Commands that aren't environment-based**, such as [`auth`](<Commands/Auth>) or [`init`](<Commands/Init>), run once and ignore the group
