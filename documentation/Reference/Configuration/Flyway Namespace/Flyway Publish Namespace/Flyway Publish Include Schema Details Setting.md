---
subtitle: flyway.publish.includeSchemaDetails
---

{% include enterprise.html %}

{% include preview.html %}

## Description

Whether to include schema details when publishing results to
[Flyway Insights](https://documentation.red-gate.com/flyway/flyway-insights).

When set to `false`, drift results are still published, showing whether drift occurred and how many objects were unexpected,
missing or different, along with each object's type. Object names, schema names and object definitions aren't sent.
[`checkDriftOnMigrate`](<Configuration/Flyway Namespace/Flyway Check Drift On Migrate Setting>) is skipped, as it
requires schema snapshots to be stored in Flyway Insights.

## Type

Boolean

## Default

`true`

## Usage

### Flyway Desktop

This can't be configured via Flyway Desktop, although it will be honored.

### Command-line

```bash
./flyway check -drift -publishResult=true -publish.includeSchemaDetails=false
```

### TOML Configuration File

```toml
[flyway.publish]
includeSchemaDetails = false
```

### Environment Variable

```properties
FLYWAY_PUBLISH_INCLUDE_SCHEMA_DETAILS=false
```
