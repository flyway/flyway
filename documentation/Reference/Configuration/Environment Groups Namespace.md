---
subtitle: Environment Groups
---

{% include preview.html %}

{% include commandlineonly.html %}

An environment group is a named set of [environments](<Configuration/Environments Namespace>) that you work with together, such as all your production databases or all the databases in one region. An environment can belong to more than one group.

An environment joins a group by listing it in its [`environmentGroups`](<Configuration/Environments Namespace/Environment Environment Groups Setting>) setting.

To run a command against a group, see [`environmentGroup`](<Configuration/Flyway Namespace/Flyway Environment Group Setting>).

## Default groups

Flyway has six default groups: `dev`, `test`, `staging`, `prod`, `shadow` and `build`. You can use them without defining them.

You can define a group with the same name as a default group, for example to set its [`displayName`](<Configuration/Environment Groups Namespace/Environment Group Display Name Setting>). Your definition is merged with the default one.

## TOML Configuration

```toml
[environmentGroups.europe]
displayName = "European production databases"

[environmentGroups.prod]
displayName = "Production"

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

## Group names

Group names are case-sensitive, so `Prod` and `prod` are separate groups. Flyway warns if you define groups whose names differ only by case.

When an environment lists a group that isn't defined, or `environmentGroup` names one that isn't, running a command against a group fails, even if that environment isn't in the group you selected.

## Limitations

Environment groups can be defined only in TOML configuration files. They aren't supported in `.conf` files, the Maven plugin, the Gradle plugin or the Java API.
