# Développement

[← Retour au README](../README.md)

Architecture, compilation, release et versions utilisées.

## Architecture

```
.  (racine)      → LolMC.jar         serveur de jeu : la partie complète
bungee-plugin/   → LolMC-Bungee.jar  proxy : file d'attente, groupes, retour au serveur d'origine
```

Deux `pom.xml` indépendants (pas de module Maven parent), à compiler séparément. Sans BungeeCord, `LolMC.jar` fonctionne seul : les joueurs passent alors par `/roles`, `/queue` et `/party` au lieu du proxy (`bridge.enabled: false`).

## Compilation et release

Prérequis : **JDK 25** et **Maven 3.6.3+**.

```bash
mvn package                      # → target/lol-minecraft-1.0.0.jar
cd bungee-plugin && mvn package  # → bungee-plugin/target/LolMC-Bungee-1.0.0.jar
```

Les JAR embarquent leurs dépendances (maven-shade-plugin). L'API BungeeCord est téléchargée depuis le dépôt SpigotMC.

`./release.sh <version> [token_github]` compile les deux projets, pousse le tag `v<version>` et publie la release GitHub avec les deux JAR (token lu aussi dans `GITHUB_TOKEN` ou `git config github.token`).

Une release publiée depuis le site GitHub reçoit aussi ses deux JAR toute seule : `.github/workflows/release.yml` les compile et les joint quelques minutes après la publication.

Sur chaque push et pull request vers `main`, GitHub Actions compile les deux projets et publie les JAR en artefact (`.github/workflows/build.yml`), et une analyse Qodana tourne (`.github/workflows/qodana_code_quality.yml`).

## Stack technique

| Composant | Version |
|-----------|---------|
| Paper API | 26.3 build 190 (api-version 26.3) |
| Java | 25 |
| SQLite JDBC | 3.53.4.0 |
| MySQL Connector/J | 26.7.0 |
| Multiverse-Core | 4.3.12 (soft-depend) |
| BungeeCord API | 1.21-R0.4 |
| maven-compiler-plugin / maven-shade-plugin | 3.16.0 / 3.6.2 |

Les dépendances transitives vulnérables de paper-api (plexus-utils, commons-lang3, log4j-api) et de l'API BungeeCord (netty-codec-compression) sont épinglées dans `dependencyManagement`.
