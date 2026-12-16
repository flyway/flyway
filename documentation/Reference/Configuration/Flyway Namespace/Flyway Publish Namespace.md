---
subtitle: flyway.publish
---

{% include enterprise.html %}

{% include preview.html %}

This namespace contains the settings for publishing the results of your Flyway runs to
[Flyway Insights](https://documentation.red-gate.com/flyway/flyway-insights).

## Settings

| Setting                                                                                                                           | Tier       | Type    | Description                                                            |
|-----------------------------------------------------------------------------------------------------------------------------------|------------|---------|------------------------------------------------------------------------|
| [`includeSchemaDetails`](<Configuration/Flyway Namespace/Flyway Publish Namespace/Flyway Publish Include Schema Details Setting>) | Enterprise | Boolean | Whether to include object names and definitions in published results. |
| [`pipelineId`](<Configuration/Flyway Namespace/Flyway Publish Namespace/Flyway Publish Pipeline Id Setting>)                      | Enterprise | String  | The ID of the pipeline in Flyway Insights to publish results to.       |
