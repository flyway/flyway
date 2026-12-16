---
subtitle: 'Tutorial: Multi-target drift'
---

{% include enterprise.html %}

{% include preview.html %}

{% include commandlineonly.html %}

This tutorial shows you **how to check several databases for drift with one command**, and combine the results into one report.

## Introduction

When the same schema is deployed to several databases, such as one per region or customer, you usually want to know whether any of them has drifted from what was deployed. Instead of running [`check -drift`](<Commands/Check/Check Drift>) once per database, you can put the databases in an [environment group](<Configuration/Environment Groups Namespace>) and check them all at once. The [`aggregate`](<Commands/Aggregate>) command then shows which drift is shared across databases.

This tutorial assumes you have already set up drift checks for a single environment, for example by taking a snapshot on deployment with [`migrate.saveSnapshot`](<Configuration/Flyway Namespace/Flyway Migrate Namespace/Flyway Migrate Save Snapshot Setting>). See [Check Drift](<Commands/Check/Check Drift>) for the ways to provide a snapshot.

## Step 1: Define the group

Add each database as an environment in `flyway.toml`, and list the groups it belongs to:

```toml
[environmentGroups.europe]
displayName = "European production databases"

[environments.london]
url = "jdbc:sqlserver://london.example.com;databaseName=sales"
environmentGroups = ["europe", "prod"]

[environments.paris]
url = "jdbc:sqlserver://paris.example.com;databaseName=sales"
environmentGroups = ["europe", "prod"]

[environments.newyork]
url = "jdbc:sqlserver://newyork.example.com;databaseName=sales"
environmentGroups = ["prod"]
```

`prod` is one of the [default groups](<Configuration/Environment Groups Namespace#default-groups>), so it doesn't need to be defined. `europe` is defined with a display name.

Check the group with `info`, which shows the migrations for every environment in it:

```bash
flyway info -environmentGroup=europe
```

## Step 2: Check the group for drift

```bash
flyway check -drift -environmentGroup=prod
```

Flyway checks every environment in the group: `london`, `paris` and `newyork`. The order in which environments run isn't guaranteed, so don't rely on it. Each environment uses its own settings, so environments can have different credentials or snapshots.

If one environment fails, for example because it can't be reached, Flyway carries on with the others. At the end it exits with an error that names the failed environments.

## Step 3: Read the reports

Each environment writes its own report to the [aggregation bucket](<Configuration/Flyway Namespace/Flyway Aggregation Bucket Setting>), which is the `aggregation` folder by default:

```
aggregation/
  london.html
  london.json
  newyork.html
  newyork.json
  paris.html
  paris.json
```

Each report shows the group in its header. [`reportFilename`](<Configuration/Flyway Namespace/Flyway Report Filename Setting>) isn't used for these reports.

If you generate drift resolution scripts with [`generateDriftResolutionScripts`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Generate Drift Resolution Scripts Setting>), each environment writes them to its own subfolder of the [drift resolution folder](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Drift Resolution Folder Setting>), such as `drift-resolution/london/`.

## Step 4: Aggregate the reports

```bash
flyway aggregate
```

`aggregate` reads every JSON report in the aggregation bucket and writes one report to `reportFilename`, `report.html` by default. Its Drift aggregation tab shows which environments have drift and which drifted objects they share.

You can also chain the two commands. `aggregate` runs once, after `check -drift` has run against every environment:

```bash
flyway check -drift -environmentGroup=prod aggregate
```

## Step 5: Use it in a pipeline

To stop a pipeline when any environment has drifted, set [`failOnDrift`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Fail On Drift Setting>):

```bash
flyway check -drift -failOnDrift=true -environmentGroup=prod
```

## Next steps

- Run [`migrate`](<Commands/Migrate>) or [`deploy`](<Commands/Deploy>) across a group in the same way
