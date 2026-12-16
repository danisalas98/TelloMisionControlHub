# Llista de dependències — Tello Mission Control Hub

## Entorn de desenvolupament

- **Llenguatge:** Kotlin 2.4.20
- **JDK:** 27
- **IDE:** IntelliJ IDEA

## Dependències principals

| Dependència | Versió | Ús |
|---|---:|---|
| Kotlin Standard Library | 2.4.20 | Funcionalitats bàsiques de Kotlin |
| Kotlinx Coroutines Core JVM | 1.10.2 | Corrutines i gestió de concurrència |
| Gson | 2.13.2 | Serialització i deserialització JSON |

## Dependències de proves

| Dependència | Versió | Ús |
|---|---:|---|
| JUnit 4 | 4.13.1 | Execució de proves |
| JUnit Jupiter | 5.14.0 | Proves amb JUnit 5 |

## Dependències auxiliars

El projecte també utilitza biblioteques auxiliars necessàries per a l'execució de les proves i les dependències principals, com ara:

- JUnit Platform 1.14.0
- Hamcrest Core 1.3
- OpenTest4J 1.3.0
- API Guardian 1.1.2
- Annotations
- Error Prone Annotations

## Gestió de dependències

Les biblioteques s'han incorporat a la configuració del projecte IntelliJ IDEA. El projecte no utilitza Gradle ni Maven per gestionar-les.

Les versions indicades corresponen a les biblioteques utilitzades en l'entorn de desenvolupament del projecte.