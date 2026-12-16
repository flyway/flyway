---
subtitle: environmentGroups.*.displayName
---

{% include preview.html %}

{% include commandlineonly.html %}

## Description

A readable name for an [environment group](<Configuration/Environment Groups Namespace>).

## Type

String

## Default

None

Flyway's [default groups](<Configuration/Environment Groups Namespace#default-groups>) don't have a display name. To give one a display name, define it with your own `displayName`, as in the TOML example below.

## Usage

### TOML Configuration File

```toml
[environmentGroups.prod]
displayName = "Production"
```
