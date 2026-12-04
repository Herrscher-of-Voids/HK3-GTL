package com.sirin.hk3gtl.common.multiblock.build;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.MEStorage;
import com.gregtechceu.gtceu.api.block.MetaMachineBlock;
import com.gregtechceu.gtceu.common.block.LampBlock;
import com.lowdragmc.lowdraglib.utils.BlockInfo;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import org.gtlcore.gtlcore.api.pattern.AdvancedBlockPattern;
import org.gtlcore.gtlcore.common.item.UltimateTerminalBehavior.AutoBuildSetting;
import org.gtlcore.gtlcore.integration.ae2.WirelessTerminalGridResolver;
import org.slf4j.Logger;
import oshi.util.tuples.Triplet;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 为逐格建造提供可回退的物品与AE材料预留，所有操作限服务器线程。
 */
public final class Hk3BuildMaterials {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<String> POSITION_ONLY_TAGS = Set.of("id", "x", "y", "z");
    private static final Set<String> STACKED_PROPERTIES = Set.of("candles", "pickles", "eggs", "layers", "flower_amount");
    private static final Set<String> RESOURCE_PROPERTIES = Set.of("charges", "honey_level", "level", "age", "stage");

    private final ServerPlayer player;
    private final ServerLevel level;
    private final AutoBuildSetting setting;
    private final Map<BlockState, CompoundTag> defaultTags = new IdentityHashMap<>();
    private final Map<BlockState, Material> materialTypes = new IdentityHashMap<>();
    private final Object2IntOpenHashMap<AEItemKey> aePool = new Object2IntOpenHashMap<>();
    private final LinkedHashMap<AEItemKey, Long> pendingDrops = new LinkedHashMap<>();
    private IActionSource cachedSource;
    private boolean tickActive;
    private boolean tickStorageResolved;
    private MEStorage tickStorage;
    private IItemHandler lastInvHandler;
    private int lastInvSlot = -1;
    private long pendingDropTotal;

    public Hk3BuildMaterials(ServerPlayer player, AutoBuildSetting setting) {
        this.player = player;
        this.level = player.serverLevel();
        this.setting = setting;
    }

    void beginTick() {
        tickActive = true;
        tickStorageResolved = false;
        tickStorage = null;
    }

    void endTick() {
        RuntimeException failure = null;
        try {
            flushDeliveries();
        } catch (RuntimeException error) {
            failure = error;
        }
        if (!aePool.isEmpty()) {
            MEStorage storage = tickStorage;
            IActionSource source = actionSource();
            for (var entry : aePool.object2IntEntrySet()) {
                int remaining = entry.getIntValue();
                if (remaining <= 0) continue;
                try {
                    refundPooled(entry.getKey(), remaining, storage, source);
                } catch (RuntimeException error) {
                    if (failure == null) failure = error;
                    else failure.addSuppressed(error);
                }
            }
            aePool.clear();
        }
        tickActive = false;
        tickStorageResolved = false;
        tickStorage = null;
        if (failure != null) throw failure;
    }

    private IActionSource actionSource() {
        if (cachedSource == null) cachedSource = IActionSource.ofPlayer(player);
        return cachedSource;
    }

    private MEStorage resolveTickStorage() {
        if (!tickActive) return findAeStorage();
        if (!tickStorageResolved) {
            tickStorageResolved = true;
            tickStorage = findAeStorage();
        }
        return tickStorage;
    }

    public boolean isSupported() {
        return setting.getRepeatCount() == 0 && !setting.isDismantleMode() && !setting.isReplaceMode()
                && !setting.isFlipped() && setting.isNoHatchMode() && setting.getBlocks().isEmpty();
    }

    /** 预扣一个目标方块的物品；不支持或材料不足时返回null，来源异常则中止任务。 */
    public Reservation reserve(BlockState expected, CompoundTag templateTag) {
        requireServerThread(player);
        if (!isSupported()) return null;
        if (player.isCreative()) return new Reservation(player);
        if (!supportedTag(expected, templateTag)) return null;
        Material material = materialTypes.computeIfAbsent(expected, this::resolveMaterial);
        if (material.stack.isEmpty()) return null;

        int count = material.count;
        if (count < 1) return null;
        if (setting.isAeMode()) {
            Reservation reservation = reserveFromAe(material.key, count);
            if (reservation != null) return reservation;
        }
        return reserveFromInventory(material.stack, count);
    }

    private Material resolveMaterial(BlockState state) {
        if (state.isAir() || !supportedState(state)) return new Material(ItemStack.EMPTY, null, 0);
        if (state.getBlock() instanceof LampBlock lamp) {
            ItemStack wanted = new ItemStack(lamp);
            wanted.setTag(lamp.getTagFromState(state));
            return new Material(wanted, AEItemKey.of(wanted), 1);
        }
        BlockInfo info = new BlockInfo(state);
        ItemStack wanted = info.getItemStackForm();
        // 同一状态只解析一次；两个候选仍验证终端没有隐含电压替换。
        List<ItemStack> candidates = setting.apply(new BlockInfo[]{info, info});
        if (wanted.isEmpty() || !(wanted.getItem() instanceof BlockItem) || candidates.size() != 2
                || candidates.stream().anyMatch(candidate -> !ItemStack.isSameItemSameTags(wanted, candidate)))
            return new Material(ItemStack.EMPTY, null, 0);
        ItemStack single = wanted.copyWithCount(1);
        return new Material(single, AEItemKey.of(single), materialCount(state));
    }

    private record Material(ItemStack stack, AEItemKey key, int count) {}

    /** 创造原稿测试允许活塞头、双格门及历史实体数据，不改变生存材料策略。 */
    Reservation reserveCreativeBlueprint() {
        requireServerThread(player);
        return player.isCreative() && isSupported() ? new Reservation(player) : null;
    }

    private Reservation reserveFromInventory(ItemStack wanted, int count) {
        Reservation reservation = new Reservation(player);
        boolean complete = false;
        try {
            while (count > 0) {
                IItemHandler handler = null;
                int slot = -1;
                int available = 0;
                if (lastInvHandler != null && lastInvSlot >= 0 && lastInvSlot < lastInvHandler.getSlots()) {
                    ItemStack cached = lastInvHandler.getStackInSlot(lastInvSlot);
                    if (!cached.isEmpty() && ItemStack.isSameItemSameTags(wanted, cached)) {
                        handler = lastInvHandler;
                        slot = lastInvSlot;
                        available = cached.getCount();
                    }
                }
                if (handler == null) {
                    Triplet<ItemStack, IItemHandler, Integer> found = AdvancedBlockPattern.foundItem(
                            player, List.of(wanted), item -> item instanceof BlockItem);
                    if (found == null || found.getA() == null || found.getB() == null || found.getC() == null
                            || found.getA().isEmpty() || !ItemStack.isSameItemSameTags(wanted, found.getA())) return null;
                    handler = found.getB();
                    slot = found.getC();
                    available = found.getA().getCount();
                    lastInvHandler = handler;
                    lastInvSlot = slot;
                }
                if (slot < 0 || slot >= handler.getSlots()) return null;
                int taking = Math.min(count, available);
                ItemStack simulated = handler.extractItem(slot, taking, true);
                if (!exact(simulated, wanted, taking)) return null;
                ItemStack extracted = handler.extractItem(slot, taking, false);
                if (extracted == null || !extracted.isEmpty()
                        && (!ItemStack.isSameItemSameTags(extracted, wanted) || extracted.getCount() > taking))
                    throw invalidProvider("背包提取返回了错误物品或数量");
                if (!extracted.isEmpty()) reservation.addDebit(new Debit(extracted.copy(), handler, slot, null, null));
                if (!exact(extracted, wanted, taking)) return null;
                count -= taking;
            }
            complete = true;
            return reservation;
        } finally {
            if (!complete) reservation.close();
        }
    }

    private Reservation reserveFromAe(AEItemKey key, int count) {
        if (key == null) return null;
        if (tickActive) {
            int pooled = aePool.getInt(key);
            if (pooled >= count) {
                aePool.put(key, pooled - count);
                return new Reservation(player, aePool, key, count);
            }
            MEStorage storage = resolveTickStorage();
            if (storage == null) return null;
            int need = count - pooled;
            int want = Math.max(need, 512);
            IActionSource source = actionSource();
            long simulated = checkedAmount(storage.extract(key, want, Actionable.SIMULATE, source), want);
            if (simulated < need) return null;
            int fetch = (int) simulated;
            long extracted = checkedAmount(storage.extract(key, fetch, Actionable.MODULATE, source), fetch);
            int total = pooled + (int) extracted;
            if (total < count) {
                if (total > 0) aePool.put(key, total);
                return null;
            }
            aePool.put(key, total - count);
            return new Reservation(player, aePool, key, count);
        }
        MEStorage storage = findAeStorage();
        if (storage == null) return null;
        IActionSource source = actionSource();
        long simulated = checkedAmount(storage.extract(key, count, Actionable.SIMULATE, source), count);
        if (simulated != count) return null;
        long extracted = checkedAmount(storage.extract(key, count, Actionable.MODULATE, source), count);
        Reservation reservation = new Reservation(player);
        if (extracted > 0) reservation.addDebit(new Debit(key.toStack((int) extracted), null, -1, storage, key));
        if (extracted == count) return reservation;
        reservation.close();
        return null;
    }

    private MEStorage findAeStorage() {
        IGrid grid = null;
        GlobalPos bound = setting.getBoundAE();
        if (bound != null && bound.dimension().equals(level.dimension()) && level.hasChunkAt(bound.pos())) {
            var blockEntity = level.getBlockEntity(bound.pos());
            IGridNode node = blockEntity == null ? null : AdvancedBlockPattern.getGridNode(blockEntity);
            // AE2 15的NetworkStorage不做玩家鉴权，坐标绑定不能作为共享网络的提取凭据。
            if (node != null && node.isActive() && player.getUUID().equals(node.getOwningPlayerProfileId())
                    && level.mayInteract(player, bound.pos())) grid = node.getGrid();
        }
        // 共享网络须持有已绑定、有电且通过真实无线距离检查的终端，不能仅凭存储API的ActionSource。
        if (grid == null) grid = WirelessTerminalGridResolver.find(player, level);
        return grid == null ? null : grid.getStorageService().getInventory();
    }

    /** 每份掉落只交付一次；外部提供方抛错后不重试未知份额，未触碰的掉落仍投放给玩家。 */
    void deliver(List<ItemStack> drops) {
        requireServerThread(player);
        if (tickActive) {
            for (int i = 0, len = drops.size(); i < len; i++) {
                ItemStack stack = drops.get(i);
                if (stack.isEmpty()) continue;
                AEItemKey key = AEItemKey.of(stack);
                if (key == null) continue;
                int amount = stack.getCount();
                pendingDrops.merge(key, (long) amount, Long::sum);
                pendingDropTotal += amount;
            }
            if (pendingDropTotal >= 4096 || pendingDrops.size() >= 128) flushDeliveries();
            return;
        }
        int claimed = 0;
        try {
            MEStorage storage = setting.isAeMode() ? findAeStorage() : null;
            IActionSource source = actionSource();
            for (; claimed < drops.size();) {
                ItemStack remainder = drops.get(claimed++).copy();
                if (remainder.isEmpty()) continue;
                AEItemKey key = AEItemKey.of(remainder);
                if (storage != null && key != null) {
                    long inserted = checkedAmount(storage.insert(key,remainder.getCount(),Actionable.MODULATE,
                            source),remainder.getCount());
                    remainder.shrink((int)inserted);
                }
                if (!remainder.isEmpty()) {
                    var visited = java.util.Collections.newSetFromMap(new IdentityHashMap<IItemHandler, Boolean>());
                    var handler = player.getCapability(ForgeCapabilities.ITEM_HANDLER).resolve().orElse(null);
                    remainder = insertNested(handler,remainder,visited,0);
                }
                if (!remainder.isEmpty()) player.getInventory().add(remainder);
                if (!remainder.isEmpty() && player.drop(remainder,false) == null)
                    throw invalidProvider("拆除余量无法投放");
            }
        } catch (RuntimeException failure) {
            LOGGER.error("拆除掉落交付结果未知，当前份额不重试；未处理掉落继续投放",failure);
            for (; claimed < drops.size(); claimed++) {
                try { if (!drops.get(claimed).isEmpty()) player.drop(drops.get(claimed).copy(),false); }
                catch (RuntimeException fallback) { failure.addSuppressed(fallback); }
            }
            throw failure;
        }
    }

    void flushDeliveries() {
        if (pendingDrops.isEmpty()) return;
        MEStorage storage = setting.isAeMode() ? resolveTickStorage() : null;
        IActionSource source = actionSource();
        IItemHandler playerHandler = null;
        boolean handlerResolved = false;
        var iterator = pendingDrops.entrySet().iterator();
        try {
            while (iterator.hasNext()) {
                var entry = iterator.next();
                AEItemKey key = entry.getKey();
                long remaining = entry.getValue();
                iterator.remove();
                pendingDropTotal -= remaining;
                if (storage != null) {
                    long inserted = checkedAmount(storage.insert(key, remaining, Actionable.MODULATE, source), remaining);
                    remaining -= inserted;
                }
                if (remaining > 0) {
                    if (!handlerResolved) {
                        handlerResolved = true;
                        playerHandler = player.getCapability(ForgeCapabilities.ITEM_HANDLER).resolve().orElse(null);
                    }
                    deliverToPlayer(key, remaining, playerHandler);
                }
            }
        } catch (RuntimeException failure) {
            LOGGER.error("拆除掉落交付结果未知，当前份额不重试；未处理掉落继续投放", failure);
            while (iterator.hasNext()) {
                var entry = iterator.next();
                AEItemKey key = entry.getKey();
                long remaining = entry.getValue();
                iterator.remove();
                pendingDropTotal -= remaining;
                int maxStack = Math.max(1, key.getMaxStackSize());
                while (remaining > 0) {
                    int part = (int) Math.min(maxStack, remaining);
                    remaining -= part;
                    try { player.drop(key.toStack(part), false); }
                    catch (RuntimeException fallback) { failure.addSuppressed(fallback); }
                }
            }
            throw failure;
        } finally {
            pendingDropTotal = 0;
        }
    }

    private void deliverToPlayer(AEItemKey key, long remaining, IItemHandler playerHandler) {
        int maxStack = Math.max(1, key.getMaxStackSize());
        while (remaining > 0) {
            int part = (int) Math.min(maxStack, remaining);
            remaining -= part;
            ItemStack remainder = key.toStack(part);
            if (playerHandler != null) {
                var visited = java.util.Collections.newSetFromMap(new IdentityHashMap<IItemHandler, Boolean>());
                remainder = insertNested(playerHandler, remainder, visited, 0);
            }
            if (!remainder.isEmpty()) player.getInventory().add(remainder);
            if (!remainder.isEmpty() && player.drop(remainder, false) == null)
                throw invalidProvider("拆除余量无法投放");
        }
    }

    private void refundPooled(AEItemKey key, int remaining, MEStorage storage, IActionSource source) {
        long left = remaining;
        if (storage != null) {
            long inserted = checkedAmount(storage.insert(key, left, Actionable.MODULATE, source), left);
            left -= inserted;
        }
        if (left <= 0) return;
        int maxStack = Math.max(1, key.getMaxStackSize());
        while (left > 0) {
            int part = (int) Math.min(maxStack, left);
            left -= part;
            ItemStack refund = key.toStack(part);
            player.getInventory().add(refund);
            if (!refund.isEmpty() && player.drop(refund, false) == null) throw invalidProvider("无法投放退款余量");
        }
    }

    private static ItemStack insertNested(IItemHandler handler, ItemStack stack, Set<IItemHandler> visited, int depth) {
        if (handler == null || depth >= 16 || !visited.add(handler)) return stack;
        for (int slot=0; slot<handler.getSlots() && !stack.isEmpty(); slot++) {
            var nested = handler.getStackInSlot(slot).getCapability(ForgeCapabilities.ITEM_HANDLER).resolve().orElse(null);
            stack = insertNested(nested,stack,visited,depth+1);
        }
        return stack.isEmpty() ? stack : ItemHandlerHelper.insertItemStacked(handler,stack,false);
    }

    private boolean supportedTag(BlockState state, CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return true;
        CompoundTag defaults = defaultTags.computeIfAbsent(state, key -> {
            if (!(key.getBlock() instanceof EntityBlock entityBlock)) return new CompoundTag();
            var entity = entityBlock.newBlockEntity(BlockPos.ZERO, key);
            return entity == null ? new CompoundTag() : entity.saveWithFullMetadata();
        });
        if (defaults.isEmpty() || tag.contains("id") && !Objects.equals(tag.get("id"), defaults.get("id"))) return false;
        for (String key : tag.getAllKeys()) {
            if (POSITION_ONLY_TAGS.contains(key)) continue;
            if (!(state.getBlock() instanceof MetaMachineBlock) || !Objects.equals(tag.get(key), defaults.get(key))) return false;
        }
        return true;
    }

    private static int materialCount(BlockState state) {
        for (var property : state.getProperties()) {
            Comparable<?> value = state.getValue(property);
            if (value instanceof Integer number && (STACKED_PROPERTIES.contains(property.getName()) && number != 1
                    || RESOURCE_PROPERTIES.contains(property.getName()) && number != 0
                    && !(state.getBlock() instanceof LightBlock && "level".equals(property.getName())))
                    || "eye".equals(property.getName()) && Boolean.TRUE.equals(value)) return -1;
        }
        return state.getBlock() instanceof SlabBlock && state.getValue(SlabBlock.TYPE) == SlabType.DOUBLE ? 2 : 1;
    }

    private static boolean supportedState(BlockState state) {
        return state.getFluidState().isEmpty() && !(state.getBlock() instanceof DoublePlantBlock)
                && !(state.getBlock() instanceof DoorBlock) && !(state.getBlock() instanceof BedBlock);
    }

    private static boolean exact(ItemStack stack, ItemStack wanted, int count) {
        return stack != null && stack.getCount() == count && ItemStack.isSameItemSameTags(stack, wanted);
    }

    private static long checkedAmount(long amount, long requested) {
        if (amount < 0 || amount > requested) throw invalidProvider("AE返回数量超出请求范围");
        return amount;
    }

    private static IllegalStateException invalidProvider(String message) {
        LOGGER.error("HK3GTL材料来源违反事务约定：{}；结果未知时拒绝猜测补发", message);
        return new IllegalStateException(message);
    }

    private static void requireServerThread(ServerPlayer player) {
        if (!player.server.isSameThread()) throw new IllegalStateException("材料事务必须运行在服务器线程");
    }

    private static void refund(ServerPlayer player, Debit debit) {
        ItemStack remainder;
        if (debit.storage != null) {
            int count = debit.stack.getCount();
            long inserted = checkedAmount(debit.storage.insert(debit.key, count, Actionable.MODULATE,
                    IActionSource.ofPlayer(player)), count);
            remainder = debit.stack.copyWithCount(count - (int) inserted);
        } else if (debit.slot < 0 || debit.slot >= debit.handler.getSlots()) {
            remainder = debit.stack.copy();
        } else {
            remainder = debit.handler.insertItem(debit.slot, debit.stack.copy(), false);
            if (remainder == null || !remainder.isEmpty() && (!ItemStack.isSameItemSameTags(remainder, debit.stack)
                    || remainder.getCount() > debit.stack.getCount())) throw invalidProvider("背包退款返回了错误物品或数量");
        }
        if (remainder.isEmpty()) return;
        ItemStack refund = remainder.copy();
        player.getInventory().add(refund);
        if (!refund.isEmpty() && player.drop(refund, false) == null) throw invalidProvider("无法投放退款余量");
    }

    private record Debit(ItemStack stack, IItemHandler handler, int slot, MEStorage storage, AEItemKey key) {}

    /** 放置成功调用commit；未提交的预留在close时退回原来源。 */
    public static final class Reservation implements AutoCloseable {
        private final ServerPlayer player;
        private List<Debit> debits;
        private Object2IntOpenHashMap<AEItemKey> pool;
        private AEItemKey pooledKey;
        private int pooledCount;
        private boolean settled;

        private Reservation(ServerPlayer player) { this.player = player; }

        private Reservation(ServerPlayer player, Object2IntOpenHashMap<AEItemKey> pool, AEItemKey key, int count) {
            this.player = player;
            this.pool = pool;
            this.pooledKey = key;
            this.pooledCount = count;
        }

        private void addDebit(Debit debit) {
            if (debits == null) debits = new ArrayList<>(2);
            debits.add(debit);
        }

        public void commit() {
            requireServerThread(player);
            if (settled) throw new IllegalStateException("材料事务已结算");
            settled = true;
            if (debits != null) debits.clear();
            pool = null;
        }

        @Override
        public void close() {
            requireServerThread(player);
            if (settled) return;
            settled = true;
            if (pool != null) {
                pool.addTo(pooledKey, pooledCount);
                pool = null;
                return;
            }
            if (debits == null || debits.isEmpty()) return;
            RuntimeException failure = null;
            for (int i = debits.size() - 1; i >= 0; i--) {
                try {
                    refund(player, debits.get(i));
                } catch (RuntimeException exception) {
                    // 提供方可能已写入后抛错，未知结果不重试、不凭空补发；其余已知预扣仍逐项退还。
                    LOGGER.error("HK3GTL退款结果未知，材料事务中止；不自动重试以免复制物品", exception);
                    if (failure == null) failure = exception;
                    else failure.addSuppressed(exception);
                }
            }
            debits.clear();
            if (failure != null) throw failure;
        }
    }
}
