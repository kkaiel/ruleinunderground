# ServerRules 1.0.1

## Build
Run `mvn --batch-mode clean package` with Java 21 or newer.

## Rules
- Player-placed chest, trapped chest, barrel and every copper chest variant: Overworld Y >= 100 only.
- Player-placed storage containers create a 2-block (X/Y/Z) protected radius; normal block placement, fluids, falling blocks and piston movement are blocked inside it.
- Natural containers remain breakable/lootable; natural Nether/End containers cannot receive items.
- Work and automation blocks listed in `ServerRulesPlugin#isRestrictedWorkBlock` can only be placed/used at Y >= 30.
- ImmortalEnchant GUI commands remain admin-only.
