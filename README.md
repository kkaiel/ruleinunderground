# ServerRules 1.0.2

## Placement item-consumption fix

This version adds a pre-flight `PlayerInteractEvent` guard for normal right-click block placement. It denies item use and block interaction before vanilla enters the block-placement pipeline when a placement would violate:

- Chest/barrel/copper-chest dimension and Y=100 rules
- Restricted work-block Y=30 rule
- Player storage protection radius

The existing `BlockPlaceEvent` validation remains as a secondary safety check. No item refund or manual item-stack mutation is performed, avoiding refund-based duplication.

## Build

Run `mvn clean package` with the Maven Paper API dependency available. The resulting jar is under `target/`.

Note: this source was not compiled or tested against a live Paper server in the current environment. The project retains its existing Paper API dependency version; verify compatibility with the server's exact API before deployment.
