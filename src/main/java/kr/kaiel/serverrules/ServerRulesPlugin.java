package kr.kaiel.serverrules;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.block.Action;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class ServerRulesPlugin extends JavaPlugin implements Listener {
    private static final int CHEST_MIN_Y = 100;
    private static final int WORK_MIN_Y = 30;
    private static final int PROTECTION_RADIUS = 2;

    // world UUID;x;y;z - kept compatible with the existing placed-containers.yml.
    private final Set<String> protectedStorage = new HashSet<>();
    private File dataFile;
    private YamlConfiguration data;

    @Override
    public void onEnable() {
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            getLogger().severe("Could not create plugin data folder.");
        }
        dataFile = new File(getDataFolder(), "placed-containers.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        protectedStorage.addAll(data.getStringList("containers"));
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("ServerRules enabled. Loaded " + protectedStorage.size() + " protected storage blocks.");
    }

    @Override
    public void onDisable() {
        saveStorageData();
    }

    /* ---------------------------------------------------------------------
       Placement rules. Cancelling the Bukkit placement event is intentional:
       do not remove a block after placement and do not manually refund items.
       A cancelled BlockPlaceEvent/BlockMultiPlaceEvent must not consume them.
       --------------------------------------------------------------------- */

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Block placed = event.getBlockPlaced();
        Material type = placed.getType();

        if (isChestOrBarrel(type)) {
            if (placed.getWorld().getEnvironment() != World.Environment.NORMAL) {
                deny(event, "네더와 엔드에는 플레이어 보관함을 설치할 수 없습니다.");
                return;
            }
            if (placed.getY() < CHEST_MIN_Y) {
                deny(event, "상자와 통은 오버월드 Y=100 이상에서만 설치할 수 있습니다.");
                return;
            }
        }

        if (isRestrictedWorkBlock(type) && placed.getY() < WORK_MIN_Y) {
            deny(event, "이 작업용 블록은 Y=30 이상에서만 설치할 수 있습니다.");
            return;
        }

        // Check every block affected by multi-block placement, not just its anchor.
        if (touchesProtectedStorageZone(event)) {
            deny(event, "플레이어 보관함 주변 반경 2블록에는 블록을 설치할 수 없습니다.");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlaceRecord(BlockPlaceEvent event) {
        boolean changed = false;

        Block block = event.getBlockPlaced();
        if (isProtectedStorage(block.getType())) {
            changed |= protectedStorage.add(key(block));
        }

        // Double chests and other multi-place blocks can occupy more than one
        // block position. Record every resulting storage half so a player-made
        // double chest is never mistaken for a naturally generated container.
        if (event instanceof BlockMultiPlaceEvent multi) {
            for (BlockState replaced : multi.getReplacedBlockStates()) {
                Block part = replaced.getBlock();
                if (isProtectedStorage(part.getType())) {
                    changed |= protectedStorage.add(key(part));
                }
            }
        }

        if (changed) saveStorageData();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (protectedStorage.remove(key(event.getBlock()))) saveStorageData();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        removeExplodedStorage(event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        removeExplodedStorage(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        Block target = event.getBlockClicked().getRelative(event.getBlockFace());
        if (insideStorageZone(target)) {
            // Cancelling the bucket event before the server places the liquid
            // preserves the filled bucket. Never issue a manual refund.
            event.setCancelled(true);
            event.getPlayer().sendMessage("플레이어 보관함 주변 반경 2블록에는 액체를 설치할 수 없습니다.");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLiquidFlow(BlockFromToEvent event) {
        if (insideStorageZone(event.getToBlock())) event.setCancelled(true);
    }

    /* ---------------------------------------------------------------------
       Falling blocks and anvils.
       --------------------------------------------------------------------- */

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFallingBlockLand(EntityChangeBlockEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof FallingBlock falling)) return;

        Block target = event.getBlock();
        Material fallingType = falling.getBlockData().getMaterial();

        // Anvils may fall through the height boundary, but cannot land or deal
        // falling-anvil damage in the restricted underground range. Remove the
        // entity and create exactly one matching item to avoid a duplicate.
        if (isAnvil(fallingType) && target.getY() < WORK_MIN_Y) {
            event.setCancelled(true);
            Location dropAt = falling.getLocation().clone();
            falling.remove();
            dropAt.getWorld().dropItemNaturally(dropAt, new ItemStack(fallingType, 1));
            return;
        }

        if (insideStorageZone(target)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFallingAnvilDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof FallingBlock falling)) return;
        if (!isAnvil(falling.getBlockData().getMaterial())) return;
        if (falling.getLocation().getBlockY() < WORK_MIN_Y
                || event.getEntity().getLocation().getBlockY() < WORK_MIN_Y) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPhysics(BlockPhysicsEvent event) {
        Material type = event.getBlock().getType();
        String name = type.name();
        boolean gravityBlock = type == Material.SAND || type == Material.RED_SAND
                || type == Material.GRAVEL || name.endsWith("CONCRETE_POWDER");
        if (gravityBlock && insideStorageZone(event.getBlock())) event.setCancelled(true);
    }

    /* ---------------------------------------------------------------------
       Underground work-block restrictions and redstone/piston safeguards.
       --------------------------------------------------------------------- */

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRestrictedRedstone(BlockRedstoneEvent event) {
        if (event.getBlock().getY() < WORK_MIN_Y && isRestrictedWorkBlock(event.getBlock().getType())) {
            event.setNewCurrent(0);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        int dx = event.getDirection().getModX();
        int dy = event.getDirection().getModY();
        int dz = event.getDirection().getModZ();
        if (event.getBlock().getY() < WORK_MIN_Y
                || pistonTouchesStorageZone(event.getBlocks(), dx, dy, dz)
                || pistonCrossesWorkHeight(event.getBlocks(), dy)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        // Retraction pulls blocks opposite the piston facing direction.
        int dx = -event.getDirection().getModX();
        int dy = -event.getDirection().getModY();
        int dz = -event.getDirection().getModZ();
        if (event.getBlock().getY() < WORK_MIN_Y
                || pistonTouchesStorageZone(event.getBlocks(), dx, dy, dz)
                || pistonCrossesWorkHeight(event.getBlocks(), dy)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRestrictedBlockInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;
        Block clicked = event.getClickedBlock();
        if (clicked.getY() < WORK_MIN_Y && isRestrictedWorkBlock(clicked.getType())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("이 작업용 블록은 Y=30 이상에서만 사용할 수 있습니다.");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRestrictedInventoryOpen(InventoryOpenEvent event) {
        Location location = event.getInventory().getLocation();
        if (location == null || location.getWorld() == null || location.getBlockY() >= WORK_MIN_Y) return;
        if (isRestrictedWorkBlock(location.getBlock().getType())) {
            event.setCancelled(true);
            if (event.getPlayer() instanceof Player player) {
                player.sendMessage("이 작업용 블록은 Y=30 이상에서만 사용할 수 있습니다.");
            }
        }
    }

    /* ---------------------------------------------------------------------
       Natural containers in every dimension: loot can be taken, but items cannot be
       inserted by players, hoppers, or inventory item pickup.
       --------------------------------------------------------------------- */

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!isNaturalContainer(top)) return;

        Inventory clicked = event.getClickedInventory();
        boolean clickedTop = clicked == top;
        InventoryAction action = event.getAction();

        // Any cursor stack placed onto a top-inventory slot is insertion,
        // regardless of Bukkit's action classification.
        boolean cursorInsertion = clickedTop
                && event.getCursor() != null && !event.getCursor().getType().isAir();

        // Number-key / offhand swaps and shift-clicks from the player inventory
        // are insertion paths even when the cursor itself is empty.
        boolean hotbarInsertion = clickedTop && (
                action == InventoryAction.HOTBAR_SWAP
                || action == InventoryAction.HOTBAR_MOVE_AND_READD);

        boolean shiftInsertion = !clickedTop && clicked != null
                && action == InventoryAction.MOVE_TO_OTHER_INVENTORY;

        // Also reject all action types that explicitly place or swap an item.
        boolean actionInsertion = clickedTop && switch (action) {
            case PLACE_ALL, PLACE_ONE, PLACE_SOME, SWAP_WITH_CURSOR,
                    HOTBAR_SWAP, HOTBAR_MOVE_AND_READD -> true;
            default -> false;
        };

        if (cursorInsertion || hotbarInsertion || shiftInsertion || actionInsertion) {
            event.setCancelled(true);
            if (event.getWhoClicked() instanceof Player player) {
                player.sendMessage("자연 생성 보관함에는 아이템을 넣을 수 없습니다.");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!isNaturalContainer(top)) return;
        int topSize = top.getSize();
        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot >= 0 && rawSlot < topSize) {
                event.setCancelled(true);
                if (event.getWhoClicked() instanceof Player player) {
                    player.sendMessage("자연 생성 보관함에는 아이템을 넣을 수 없습니다.");
                }
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHopperMove(InventoryMoveItemEvent event) {
        // Only block insertion into the natural container. Pulling loot out is allowed.
        if (isNaturalContainer(event.getDestination())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryPickup(InventoryPickupItemEvent event) {
        // Prevent a hopper/container from collecting dropped items into a natural chest/barrel.
        if (isNaturalContainer(event.getInventory())) event.setCancelled(true);
    }

    /* ---------------------------------------------------------------------
       ImmortalEnchant command access.
       --------------------------------------------------------------------- */

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onImmortalCommand(PlayerCommandPreprocessEvent event) {
        String command = event.getMessage().trim();
        if (command.startsWith("/")) command = command.substring(1);
        String[] parts = command.split("\\s+");
        if (parts.length < 2) return;

        String root = parts[0].toLowerCase(Locale.ROOT);
        if (root.contains(":")) root = root.substring(root.indexOf(':') + 1);
        String sub = parts[1].toLowerCase(Locale.ROOT);
        if (!(root.equals("immortal") || root.equals("im"))) return;
        if (!(sub.equals("enchant") || sub.equals("anvil"))) return;
        if (event.getPlayer().hasPermission("immortalenchant.admin")) return;

        event.setCancelled(true);
        event.getPlayer().sendMessage("이 명령어는 관리자만 사용할 수 있습니다.");
    }

    /* ---------------------------------------------------------------------
       Helpers.
       --------------------------------------------------------------------- */

    /**
     * Returns true only for a chest/barrel block that was not placed by a player
     * according to this plugin's persistent placement registry. This applies
     * equally to Overworld, Nether, and End inventories.
     */
    private boolean isNaturalContainer(Inventory inventory) {
        if (inventory == null) return false;

        // For single-block inventories, the inventory location is the most direct locator.
        Location location = inventory.getLocation();
        if (location != null && location.getWorld() != null) {
            Block block = location.getBlock();
            if (isChestOrBarrel(block.getType())) {
                return !protectedStorage.contains(key(block));
            }
        }

        // Double chests may expose their two halves through the holder instead.
        InventoryHolder holder = inventory.getHolder();
        if (holder instanceof DoubleChest doubleChest) {
            return isNaturalContainerHolder(doubleChest.getLeftSide())
                    || isNaturalContainerHolder(doubleChest.getRightSide());
        }
        return isNaturalContainerHolder(holder);
    }

    private boolean isNaturalContainerHolder(InventoryHolder holder) {
        if (!(holder instanceof BlockState state) || !(state instanceof Container)) return false;
        Block block = state.getBlock();
        return isChestOrBarrel(block.getType()) && !protectedStorage.contains(key(block));
    }

    private boolean touchesProtectedStorageZone(BlockPlaceEvent event) {
        Block placed = event.getBlockPlaced();
        if (insideStorageZone(placed)) return true;
        if (event instanceof BlockMultiPlaceEvent multi) {
            for (BlockState replaced : multi.getReplacedBlockStates()) {
                if (insideStorageZone(replaced.getBlock())) return true;
            }
        }
        return false;
    }

    private boolean insideStorageZone(Block block) {
        return isInsideAnyStorageZone(block.getWorld(), block.getX(), block.getY(), block.getZ());
    }

    private boolean isInsideAnyStorageZone(World world, int x, int y, int z) {
        for (String value : protectedStorage) {
            String[] parts = value.split(";");
            if (parts.length != 4 || !parts[0].equals(world.getUID().toString())) continue;
            try {
                int cx = Integer.parseInt(parts[1]);
                int cy = Integer.parseInt(parts[2]);
                int cz = Integer.parseInt(parts[3]);
                if (Math.abs(x - cx) <= PROTECTION_RADIUS
                        && Math.abs(y - cy) <= PROTECTION_RADIUS
                        && Math.abs(z - cz) <= PROTECTION_RADIUS) return true;
            } catch (NumberFormatException ignored) {
                // Ignore malformed legacy entries instead of breaking placement checks.
            }
        }
        return false;
    }

    private boolean pistonTouchesStorageZone(List<Block> movedBlocks, int dx, int dy, int dz) {
        for (Block block : movedBlocks) {
            if (insideStorageZone(block)
                    || isInsideAnyStorageZone(block.getWorld(), block.getX() + dx,
                    block.getY() + dy, block.getZ() + dz)) return true;
        }
        return false;
    }

    private boolean pistonCrossesWorkHeight(List<Block> movedBlocks, int dy) {
        for (Block block : movedBlocks) {
            if (block.getY() < WORK_MIN_Y || block.getY() + dy < WORK_MIN_Y) return true;
        }
        return false;
    }

    private boolean isChestOrBarrel(Material type) {
        String name = type.name();
        return name.equals("CHEST") || name.equals("TRAPPED_CHEST") || name.equals("BARREL")
                || name.contains("COPPER_CHEST");
    }

    private boolean isShelf(Material type) {
        String name = type.name();
        return name.equals("SHELF") || name.endsWith("_SHELF");
    }

    private boolean isProtectedStorage(Material type) {
        return isChestOrBarrel(type) || isShelf(type);
    }

    private boolean isAnvil(Material type) {
        String name = type.name();
        return name.equals("ANVIL") || name.equals("CHIPPED_ANVIL") || name.equals("DAMAGED_ANVIL");
    }

    private boolean isRestrictedWorkBlock(Material type) {
        String name = type.name();
        if (name.endsWith("SHULKER_BOX") || name.equals("ENDER_CHEST") || isShelf(type) || isAnvil(type)) {
            return true;
        }
        return switch (name) {
            case "CRAFTING_TABLE", "FURNACE", "BLAST_FURNACE", "SMOKER",
                    "HOPPER", "DISPENSER", "DROPPER", "BREWING_STAND",
                    "GRINDSTONE", "SMITHING_TABLE", "CARTOGRAPHY_TABLE", "LOOM",
                    "STONECUTTER", "ENCHANTING_TABLE", "LECTERN", "COMPOSTER",
                    "FLETCHING_TABLE", "CRAFTER", "PISTON", "STICKY_PISTON",
                    "OBSERVER", "REPEATER", "COMPARATOR", "REDSTONE_TORCH",
                    "REDSTONE_WALL_TORCH" -> true;
            default -> false;
        };
    }

    private String key(Block block) {
        return block.getWorld().getUID() + ";" + block.getX() + ";" + block.getY() + ";" + block.getZ();
    }

    private void removeExplodedStorage(List<Block> blocks) {
        boolean changed = false;
        for (Block block : blocks) changed |= protectedStorage.remove(key(block));
        if (changed) saveStorageData();
    }

    private void saveStorageData() {
        if (data == null || dataFile == null) return;
        data.set("containers", new ArrayList<>(protectedStorage));
        try {
            data.save(dataFile);
        } catch (IOException ex) {
            getLogger().severe("Could not save placed container data: " + ex.getMessage());
        }
    }

    private void deny(BlockPlaceEvent event, String message) {
        Player player = event.getPlayer();
        ItemStack attemptedItem = event.getItemInHand();
        ItemStack fingerprint = attemptedItem == null ? null : attemptedItem.clone();
        int countBefore = fingerprint == null || fingerprint.getType().isAir()
                ? 0 : countSimilarItems(player, fingerprint);
        Material expectedPlacedType = event.getBlockPlaced().getType();

        // Cancel before the server completes placement. Never issue a fixed
        // refund: that would duplicate items on server versions where a
        // cancelled placement already preserves the stack.
        event.setCancelled(true);
        player.sendMessage(message);

        // Reconcile only a measured one-item deficit. This also covers servers
        // or other plugins that consume the placement item despite cancellation.
        if (fingerprint == null || fingerprint.getType().isAir() || countBefore <= 0) return;
        Bukkit.getScheduler().runTask(this, () -> {
            if (!player.isOnline()) return;
            // If another plugin ultimately allowed the placement, do not refund.
            if (!event.isCancelled() || event.getBlockPlaced().getType() == expectedPlacedType) return;

            int countAfter = countSimilarItems(player, fingerprint);
            int missing = Math.min(1, Math.max(0, countBefore - countAfter));
            if (missing == 0) {
                // Also correct a client-side predicted decrement when the
                // server-side inventory count never actually changed.
                player.updateInventory();
                return;
            }

            ItemStack refund = fingerprint.clone();
            refund.setAmount(missing);
            var leftovers = player.getInventory().addItem(refund);
            // Never drop leftovers into the world: an item may have been moved
            // out of the player inventory rather than consumed. Dropping here
            // could turn that race into a duplication exploit.
            if (!leftovers.isEmpty()) {
                getLogger().warning("Could not restore a cancelled placement item to " + player.getName()
                        + " because their inventory had no free slot. No world drop was created.");
                player.sendMessage("취소된 설치의 아이템 복구 공간이 부족합니다. 관리자에게 알려주세요.");
            }
            player.updateInventory();
        });
    }

    private int countSimilarItems(Player player, ItemStack reference) {
        int total = 0;
        PlayerInventory inventory = player.getInventory();
        for (ItemStack item : inventory.getStorageContents()) {
            if (item != null && item.isSimilar(reference)) total += item.getAmount();
        }
        for (ItemStack item : inventory.getArmorContents()) {
            if (item != null && item.isSimilar(reference)) total += item.getAmount();
        }
        ItemStack offhand = inventory.getItemInOffHand();
        if (offhand != null && offhand.isSimilar(reference)) total += offhand.getAmount();
        ItemStack cursor = player.getItemOnCursor();
        if (cursor != null && cursor.isSimilar(reference)) total += cursor.getAmount();
        return total;
    }

}
