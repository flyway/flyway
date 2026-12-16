---
subtitle: Check Drift
---

## Description

{% include enterprise.html %}

The `check -drift` command checks a target environment for drift, in order to ensure that it is still in the expected
state for running deployments.

Deployment can be aborted if drift is detected, and a report will be generated.

The report is generated using [snapshots](https://documentation.red-gate.com/display/FD/Snapshots) .

See [Drift analysis](https://documentation.red-gate.com/display/FD/Drift+analysis) for more information.

## Usage examples

### Generating report based upon a snapshot embedded in the target database

```bash
flyway check -drift -environment="Production"
```

The comparison which underlies the report is generated from the specified snapshot and a target database.
Note that if you configure your pipeline to check for drift ahead of doing a deployment, the very first time you do a
deployment, there won't be a snapshot in the database to use for the drift check. In this scenario, Flyway will succeed
but log a warning, so that the first deployment doesn't have to be treated as a special case.

### Generating report based upon a snapshot located on the filesystem

```bash
flyway check -drift -deployedSnapshot="C:\snapshot1.json" -environment="Production"
```

The comparison which underlies the report is generated from the specified snapshot and a target database.

### Generating report based upon a target environment

```bash
flyway check -drift -buildEnvironment="build" -environment="production"
```

This approach captures a snapshot of the updated build database, and uses this as the basis for the comparison against
the target database which underlies the report.
This approach will detect all drift from what is in the migrations, regardless of whether it has occurred since the last
deployment or was pre-existing.

Please note: using this approach populates the applied migrations from the schema history table of the target environment, here called "production".
As a result of this, the same behavior will be applied to the build environment, for example, if a baseline should be run or not.

### Generating report based upon applied migrations

```bash
flyway info -infoOfState="success,out_of_order" -migrationIds > appliedMigrations.txt
flyway check -drift -buildEnvironment="build" -appliedMigrations="$(cat appliedMigrations.txt) -environment="production"
```

This approach captures a snapshot of the updated build database, and uses this as the basis for the comparison against
the target database which underlies the report.
This assumes that the migrations deployed to the target environment represent the full state of that database at the
point of last deployment.

### Checking every environment in an environment group

{% include preview.html %}

```bash
flyway check -drift -environmentGroup="prod"
```

This checks every environment in the [environment group](<Configuration/Flyway Namespace/Flyway Environment Group Setting>)
`prod`. If one environment fails, the others are still checked, and Flyway exits with an error naming the environments
that failed. In a group run:

- Each environment writes its own report to the
  [aggregation bucket](<Configuration/Flyway Namespace/Flyway Aggregation Bucket Setting>) as `<environment>.html` and
  `<environment>.json`. `reportFilename` is ignored for these reports
- Each environment writes its drift resolution scripts to its own subfolder of the
  [drift resolution folder](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Drift Resolution Folder Setting>),
  such as `drift-resolution/london/`
- Only `-drift` can be used. Flyway fails with an error if `-changes`, `-code` or `-dryrun` is set

To combine the reports into one, use the [`aggregate`](<Commands/Aggregate>) command.

See [Tutorial: Multi-target drift](<Tutorials/Tutorial - Multi-target drift>) for a walkthrough.

## Parameters

### Optional

| Parameter                                                                                                                                          | Namespace | Description                                                                                                           |
|----------------------------------------------------------------------------------------------------------------------------------------------------|-----------|-----------------------------------------------------------------------------------------------------------------------|
| [`deployedSnapshot`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Deployed Snapshot Setting>)                               | check     | A snapshot matching the last known state of the target database.                                                      |
| [`buildEnvironment`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Build Environment Setting>)                               | check     | Build environment id, when using a build environment instead of a snapshot.                                           |
| [`buildUrl`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Build URL Setting>)                                               | check     | URL for the build database, when using a build environment instead of a snapshot and defining the environment inline. |
| [`failOnDrift`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Fail On Drift Setting>)                                        | check     | Return an error if drift is detected.                                                                                 |
| [`appliedMigrations`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Applied Migrations Setting>)                             | check     | Migration ids (migration versions or repeatable descriptions) to apply to create snapshots.                           |
| [`buildUser`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Build User Setting>)                                             | check     | Username for the build database.                                                                                      |
| [`buildPassword`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Build Password Setting>)                                     | check     | Password for the build database.                                                                                      |
| [`filterFile`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Filter File Setting>)                                           | check     | The path to a filter file, containing custom filtering rules for excluding objects from the comparisons.              |
| [`generateDriftResolutionScripts`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Generate Drift Resolution Scripts Setting>) | check     | Generates scripts for reverting, incorporating, or filtering the drift, if drift is detected.                         |
| [`driftResolutionFolder`](<Configuration/Flyway Namespace/Flyway Check Namespace/Flyway Check Drift Resolution Folder Setting>)                    | check     | The folder in which drift resolution scripts are generated, if drift is detected.                                     |
| [`environment`](<Configuration/Flyway Namespace/Flyway Environment Setting>)                                                                       | (root)    | The target environment id.                                                                                            |
| [`environmentGroup`](<Configuration/Flyway Namespace/Flyway Environment Group Setting>)                                                            | (root)    | The environment group to check, instead of a single environment.                                                      |
| [`aggregationBucket`](<Configuration/Flyway Namespace/Flyway Aggregation Bucket Setting>)                                                          | (root)    | The folder for per-environment reports when an environment group is set.                                              |
| [`reportFilename`](<Configuration/Flyway Namespace/Flyway Report Filename Setting>)                                                                | (root)    | The output path of the generated report.                                                                              |
| [`workingDirectory`](<Command-line Parameters/Working Directory Parameter>)                                                                        | (root)    | The directory to consider the current working directory. All relative paths will be considered relative to this.      |
| [{environment parameters}](<Configuration/Environments Namespace>)                                                                                 | (root)    | Environment configuration for the source and/or target environments.                                                  |

Universal commandline parameters are listed [here](<Command-line Parameters>).

Settings from the following sections of the [Flyway namespace](<Configuration/Flyway Namespace>) can be specified in
relation to database connections:

* General settings
* Settings in database-specific namespaces
* Settings in secrets management namespaces

When a build environment is used, settings from the following sections of
the [Flyway namespace](<Configuration/Flyway Namespace>) can also be set:

* Migration location and naming settings
* Migration reading settings
* Migration execution settings
* Flyway schema history settings
* Placeholders

_Note_:

- _Drift detection will not interrupt the execution of subsequent Flyway verb operations if they are chained. This means
  that even if a `failOnDrift` error occurs, Flyway will continue processing the remaining verb operations.
  For this reason, it is recommended to run subsequent Flyway verbs separately._

## JSON output format

```json
{
  "htmlReport": "report.html",
  "jsonReport": "report.json",
  "individualResults": [
    {
      message: null,
      stackTrace: null,
      onlyInSource: [],
      onlyInTarget: [],
      differences: [
        {
          name: "Table_1",
          schema: "dbo",
          objectType: "Table",
          definitionBefore: "CREATE TABLE Table_1 (id text)",
          definitionAfter: "CREATE TABLE Table_1 (different_id text)",
        },
      ],
      timestamp: "2022-07-22T08-08-33Z",
      database: "testdb",
      operation: "drift",
      flywayVersion: undefined,
      warnings: undefined,
    }
  ]
 }
```

## Error codes

This command can produce the following error codes:

- [Generic error codes](<Exit codes and error codes/General error codes>)
- [Check error codes](<Exit codes and error codes/Check error codes>)