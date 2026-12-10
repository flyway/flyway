---
subtitle: flyway.publish_result
redirect_from: Configuration/publish_result/
---

{% include enterprise.html %}

{% include preview.html %}

## Description

Whether to publish the result of your Flyway run to Flyway Insights.
See the [Flyway Insights documentation](https://documentation.red-gate.com/flyway/flyway-insights).

**Note:** Flyway Insights is currently in preview.

## Type

Boolean

## Default

`false`

## Usage

### Flyway Desktop

This can't be configured via Flyway Desktop, although it will be honored.

### Command-line

```bash
./flyway -publishResult=true
```

### TOML

```properties
[flyway]
publishResult = true
```

### Environment Variable

```properties
FLYWAY_PUBLISH_RESULT=true
```
