# ServerRules

Paper plugin enforcing the server's storage placement, protected storage radius, underground work-block, piston, liquid, and related rules.

## Placement cancellation and item preservation

Restricted block placements are cancelled before the placement completes. The plugin then checks the player's inventory on the next tick and restores at most one item only if the attempted item has a measured net deficit. It does not blindly refund an item when the cancelled placement already preserved it. This is intended to avoid both item loss and fixed-refund duplication.

The reconciliation covers storage slots, armor slots, offhand, and cursor. As with any inventory reconciliation, interaction with other plugins that independently move or consume the same item during that tick should be tested on the live server.

## Build

Use Java 21 and Maven:

```bash
mvn --batch-mode --no-transfer-progress clean package
```

The GitHub Actions workflow builds the JAR and uploads it as an artifact. Compilation and Paper runtime testing are still required before production use.
