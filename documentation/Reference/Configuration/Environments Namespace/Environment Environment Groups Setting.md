---
subtitle: environments.*.environmentGroups
---

{% include preview.html %}

{% include commandlineonly.html %}

## Description

The list of [environment groups](<Configuration/Environment Groups Namespace>) this environment belongs to. An environment can belong to more than one group, such as `prod` and `staging` in the examples below.

Each group must be one of the default groups or defined in your configuration, otherwise running a command against a group fails.

## Type

String array

## Default

`[]`

## Usage

### Command-line

```powershell
./flyway "-environments.london.environmentGroups=prod,staging" info
```

### TOML Configuration File

```toml
[environments.london]
url = "jdbc:sqlserver://london.example.com;databaseName=sales"
environmentGroups = ["prod", "staging"]
```

### Environment Variable

```properties
environments_london_environmentGroups=prod,staging
```
