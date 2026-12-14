package kr.kaiel.serverrules;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.inventory.Inventory;
<<<<<<< HEAD
<<<<<<< HEAD
import org.bukkit.inventory.InventoryAction;
import org.bukkit.inventory.InventoryHolder;
=======
=======
>>>>>>> 7525d3f7bf785f2f262077d0df209dac35596d9f
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.inventory.InventoryView;
>>>>>>> 7525d3f7bf785f2f262077d0df209dac35596d9f
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.Action;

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
    private static final int CHEST_RADIUS = 2;

    private final Set<String> playerContainers = new HashSet<>();
    private File dataFile;
    private YamlConfiguration data;

    @Override
    public void onEnable() {
        dataFile = new File(getDataFolder(), "placed-containers.yml");
        if (!getDataFolder().exists()) getDataFolder().mkdirs();
        data = YamlConfiguration.loadConfiguration(dataFile);
        playerContainers.addAll(data.getStringList("containers"));
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("ServerRules enabled. Loaded " + playerContainers.size() + " player containers.");
    }

    @Override
    public void onDisable() {
        saveContainerData();
    }

    /**
     * Validate placements before the server places the block. Cancelling here
     * prevents the old place-then-remove behaviour and keeps the item in hand.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        Material type = block.getType();

        if (isChestOrBarrel(type)) {
            if (block.getWorld().getEnvironment() != World.Environment.NORMAL) {
                deny(event, "네더와 엔드에는 플레이어 보관함을 설치할 수 없습니다.");
                return;
            }
            if (block.getY() < CHEST_MIN_Y) {
                deny(event, "상자와 통은 오버월드 Y=100 이상에서만 설치할 수 있습니다.");
                return;
            }
            if (isInsideAnyContainerZone(block.getWorld(), block.getX(), block.getY(), block.getZ())) {
                deny(event, "다른 보관함 주변 2블록 이내에는 블록을 설치할 수 없습니다.");
                return;
            }
        } else if (isRestrictedWorkBlock(type) && block.getY() < WORK_MIN_Y) {
            deny(event, "이 작업용 블록은 Y=30 이상에서만 설치할 수 있습니다.");
            return;
        }

        if (isInsideAnyContainerZone(block.getWorld(), block.getX(), block.getY(), block.getZ())
                || multiPlaceTouchesContainerZone(event)) {
            deny(event, "플레이어 보관함 주변 반경 2블록에는 블록을 설치할 수 없습니다.");
        }
    }

    // Record only placements that were not cancelled by this or another plugin.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlaceRecord(BlockPlaceEvent event) {
        if (isChestOrBarrel(event.getBlockPlaced().getType())) {
            playerContainers.add(key(event.getBlockPlaced()));
            saveContainerData();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (playerContainers.remove(key(event.getBlock()))) saveContainerData();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        removeExplodedContainers(event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        removeExplodedContainers(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        Block target = event.getBlockClicked().getRelative(event.getBlockFace());
        if (isInsideAnyContainerZone(target.getWorld(), target.getX(), target.getY(), target.getZ())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("플레이어 보관함 주변 반경 2블록에는 액체를 설치할 수 없습니다.");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLiquidFlow(BlockFromToEvent event) {
        Block target = event.getToBlock();
        if (isInsideAnyContainerZone(target.getWorld(), target.getX(), target.getY(), target.getZ())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFallingBlockLand(EntityChangeBlockEvent event) {
        if (!(event.getEntity() instanceof FallingBlock)) return;

        Block target = event.getBlock();
        if (isInsideAnyContainerZone(target.getWorld(), target.getX(), target.getY(), target.getZ())) {
            event.setCancelled(true);
            return;
        }

    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPhysics(BlockPhysicsEvent event) {
        Material type = event.getBlock().getType();
        if ((type == Material.SAND || type == Material.RED_SAND || type == Material.GRAVEL)
                && isInsideAnyContainerZone(event.getBlock().getWorld(),
                event.getBlock().getX(), event.getBlock().getY(), event.getBlock().getZ())) {
            event.setCancelled(true);
        }
    }

    // Restricted redstone components below Y=30 cannot output redstone power.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRestrictedRedstone(BlockRedstoneEvent event) {
        if (event.getBlock().getY() < WORK_MIN_Y
                && isRestrictedWorkBlock(event.getBlock().getType())) {
            event.setNewCurrent(0);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (event.getBlock().getY() < WORK_MIN_Y
                || pistonWouldEnterZone(event.getBlocks(), event.getDirection().getModX(),
                event.getDirection().getModY(), event.getDirection().getModZ())
                || pistonWouldCrossWorkHeight(event.getBlocks(), event.getDirection().getModY())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        int dy = -event.getDirection().getModY();
        if (event.getBlock().getY() < WORK_MIN_Y
                || pistonWouldEnterZone(event.getBlocks(), -event.getDirection().getModX(),
                -event.getDirection().getModY(), -event.getDirection().getModZ())
                || pistonWouldCrossWorkHeight(event.getBlocks(), dy)) {
            event.setCancelled(true);
        }
    }

    // Existing work blocks below Y=30 cannot be opened by right-clicking them.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRestrictedBlockInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;

        Block clicked = event.getClickedBlock();
        if (clicked.getY() < WORK_MIN_Y && isRestrictedWorkBlock(clicked.getType())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("이 작업용 블록은 Y=30 이상에서만 사용할 수 있습니다.");
        }
    }

    // Also guard inventory opens, including anvils that have fallen into the restricted range.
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

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!isNaturalNetherEndContainer(top)) return;

        InventoryAction action = event.getAction();
        boolean clickedTop = event.getClickedInventory() == top;
        boolean inserting = clickedTop && (action == InventoryAction.PLACE_ALL
                || action == InventoryAction.PLACE_ONE || action == InventoryAction.PLACE_SOME
                || action == InventoryAction.HOTBAR_SWAP
                || action == InventoryAction.HOTBAR_MOVE_AND_READD
                || action == InventoryAction.SWAP_WITH_CURSOR);
        boolean shiftInserting = !clickedTop && event.getClickedInventory() != null
                && action == InventoryAction.MOVE_TO_OTHER_INVENTORY;

        if (inserting || shiftInserting) {
            event.setCancelled(true);
            if (event.getWhoClicked() instanceof Player player) {
                player.sendMessage("네더와 엔드의 자연 생성 보관함에는 아이템을 넣을 수 없습니다.");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!isNaturalNetherEndContainer(top)) return;

        int topSize = top.getSize();
        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot >= 0 && rawSlot < topSize) {
                event.setCancelled(true);
                if (event.getWhoClicked() instanceof Player player) {
                    player.sendMessage("네더와 엔드의 자연 생성 보관함에는 아이템을 넣을 수 없습니다.");
                }
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHopperMove(InventoryMoveItemEvent event) {
        if (isNaturalNetherEndContainer(event.getDestination())) event.setCancelled(true);
    }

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

    private boolean isNaturalNetherEndContainer(Inventory inventory) {
        if (inventory == null) return false;
        InventoryHolder holder = inventory.getHolder();

        if (holder instanceof DoubleChest doubleChest) {
            return isNaturalNetherEndHolder(doubleChest.getLeftSide())
                    || isNaturalNetherEndHolder(doubleChest.getRightSide());
        }
        return isNaturalNetherEndHolder(holder);
    }

    private boolean isNaturalNetherEndHolder(InventoryHolder holder) {
        if (!(holder instanceof BlockState state) || !(state instanceof Container)) return false;
        World.Environment environment = state.getWorld().getEnvironment();
        return environment == World.Environment.NETHER || environment == World.Environment.THE_END;
    }

    private boolean multiPlaceTouchesContainerZone(BlockPlaceEvent event) {
        if (!(event instanceof BlockMultiPlaceEvent multiPlace)) return false;
        for (BlockState replaced : multiPlace.getReplacedBlockStates()) {
            Block target = replaced.getBlock();
            if (isInsideAnyContainerZone(target.getWorld(), target.getX(), target.getY(), target.getZ())) {
                return true;
            }
        }
        return false;
    }

    private boolean isInsideAnyContainerZone(World world, int x, int y, int z) {
        for (String value : playerContainers) {
            String[] p = value.split(";");
            if (p.length != 4 || !p[0].equals(world.getUID().toString())) continue;
            try {
                int cx = Integer.parseInt(p[1]);
                int cy = Integer.parseInt(p[2]);
                int cz = Integer.parseInt(p[3]);
                if (Math.abs(x - cx) <= CHEST_RADIUS && Math.abs(y - cy) <= CHEST_RADIUS
                        && Math.abs(z - cz) <= CHEST_RADIUS) return true;
            } catch (NumberFormatException ignored) {
                // Ignore malformed stored entries.
            }
        }
        return false;
    }

    private boolean pistonWouldEnterZone(List<Block> blocks, int dx, int dy, int dz) {
        for (Block block : blocks) {
            int x = block.getX() + dx;
            int y = block.getY() + dy;
            int z = block.getZ() + dz;
            if (isInsideAnyContainerZone(block.getWorld(), x, y, z)) return true;
        }
        return false;
    }

    private boolean pistonWouldCrossWorkHeight(List<Block> blocks, int dy) {
        for (Block block : blocks) {
            if (block.getY() < WORK_MIN_Y || block.getY() + dy < WORK_MIN_Y) return true;
        }
        return false;
    }

    private boolean isChestOrBarrel(Material type) {
        String name = type.name();
        return type == Material.CHEST || type == Material.TRAPPED_CHEST
                || type == Material.BARREL || name.contains("COPPER_CHEST");
    }

    private boolean isAnvil(Material type) {
        return type == Material.ANVIL || type == Material.CHIPPED_ANVIL
                || type == Material.DAMAGED_ANVIL;
    }

    private boolean isRestrictedWorkBlock(Material type) {
        String name = type.name();

        // All shulker-box colours, all copper-chest oxidation/wax variants and all shelf variants.
        if (name.endsWith("SHULKER_BOX") || name.equals("SHELF") || name.endsWith("_SHELF")) return true;

        if (isAnvil(type)) return true;

        return switch (type) {
            case CRAFTING_TABLE,
                    FURNACE, BLAST_FURNACE, SMOKER,
                    HOPPER, DISPENSER, DROPPER, BREWING_STAND,
                    GRINDSTONE, SMITHING_TABLE, CARTOGRAPHY_TABLE, LOOM,
                    STONECUTTER, ENCHANTING_TABLE, LECTERN, COMPOSTER,
                    FLETCHING_TABLE, CRAFTER,
                    PISTON, STICKY_PISTON, OBSERVER, REPEATER, COMPARATOR,
                    REDSTONE_TORCH, REDSTONE_WALL_TORCH, ENDER_CHEST -> true;
            default -> false;
        };
    }

    private String key(Block block) {
        return block.getWorld().getUID() + ";" + block.getX() + ";" + block.getY() + ";" + block.getZ();
    }

    private void removeExplodedContainers(List<Block> blocks) {
        boolean changed = false;
        for (Block block : blocks) changed |= playerContainers.remove(key(block));
        if (changed) saveContainerData();
    }

    private void saveContainerData() {
        if (data == null || dataFile == null) return;
        data.set("containers", new ArrayList<>(playerContainers));
        try {
            data.save(dataFile);
        } catch (IOException ex) {
            getLogger().severe("Could not save placed container data: " + ex.getMessage());
        }
    }

    private void deny(BlockPlaceEvent event, String message) {
        event.setCancelled(true);
        event.getPlayer().sendMessage(message);
    }
}
