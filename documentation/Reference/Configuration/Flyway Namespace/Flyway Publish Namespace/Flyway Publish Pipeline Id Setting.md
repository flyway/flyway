---
subtitle: flyway.publish.pipelineId
redirect_from: Configuration/pipeline_id/
---

{% include enterprise.html %}

{% include preview.html %}

## Description

The ID of the pipeline in [Flyway Insights](https://documentation.red-gate.com/flyway/flyway-insights) to publish results
to.

## Type

String

## Default

<i>none</i>

## Usage

### Flyway Desktop

This can't be configured via Flyway Desktop, although it will be honored.

### Command-line

```bash
./flyway migrate -publish.pipelineId="0E305365CCA981B68883AB6F81629B9D"
```

### TOML Configuration File

```toml
[flyway.publish]
pipelineId = "0E305365CCA981B68883AB6F81629B9D"
```

### Environment Variable

```properties
FLYWAY_PIPELINE_ID=0E305365CCA981B68883AB6F81629B9D
```
