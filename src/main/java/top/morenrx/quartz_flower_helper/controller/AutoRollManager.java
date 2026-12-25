package top.morenrx.quartz_flower_helper.controller;

import auviotre.enigmatic.addon.client.screens.ArtificialFlowerScreen;
import auviotre.enigmatic.addon.contents.gui.ArtificialFlowerMenu;
import auviotre.enigmatic.addon.contents.items.ArtificialFlower;
import auviotre.enigmatic.addon.registries.EnigmaticAddonItems;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;
import top.morenrx.quartz_flower_helper.config.AutoRollConfig;
import top.morenrx.quartz_flower_helper.config.TargetCriteria;
import top.morenrx.quartz_flower_helper.gui.FlowerNotificationManager;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.*;

public class AutoRollManager {
    public static final AutoRollManager INSTANCE = new AutoRollManager();

    private final TargetCriteria criteria = new TargetCriteria();
    private final Set<Integer> activeSlots = new LinkedHashSet<>();
    private final Map<Integer, Integer> slotGraceTimers = new HashMap<>();
    private final Map<Integer, Integer> slotRollCounts = new HashMap<>();
    private final RollAckTracker ackTracker = new RollAckTracker();

    // 缺少材料后自动停止刷新的延迟
    private static final int MATERIAL_BUFFER_TICKS = 60;
    private static final int ATTRIBUTE_MATERIAL_SLOT = 0;
    private static final int EFFECT_MATERIAL_SLOT = 1;
    private static final DecimalFormat PERCENT_MSG_FORMAT = new DecimalFormat("0.####", DecimalFormatSymbols.getInstance(Locale.ROOT));

    static {
        PERCENT_MSG_FORMAT.setGroupingUsed(false);
    }

    private boolean isRolling = false;
    private int activeContainerId = -1;
    private int lastRolledSlot = -1;
    private Item expectedMaterialItem = null;
    private int dispatchCooldownTicks = 0;

    private AutoRollManager() {
    }

    public TargetCriteria getCriteria() {
        return criteria;
    }

    public boolean isSlotActive(int slotId) {
        return activeSlots.contains(slotId);
    }

    public boolean isSlotInGrace(int slotId) {
        return slotGraceTimers.containsKey(slotId);
    }

    public int getSlotRollCount(int slotId) {
        return slotRollCounts.getOrDefault(slotId, 0);
    }

    public int getSlotGraceRemainingTicks(int slotId) {
        return slotGraceTimers.getOrDefault(slotId, 0);
    }

    public int getSelectedCountForSlot(int slotId, boolean creative) {
        if (isAttributeSlot(slotId)) {
            int count = 0;
            for (ResourceLocation id : criteria.getSelectedAttributes()) {
                if (creative ? isCreativeApplicableAttribute(id) : isSelectableAttribute(id)) {
                    count++;
                }
            }
            return count;
        }
        if (slotId == 4) {
            int count = 0;
            for (ResourceLocation id : criteria.getSelectedProvideEffects()) {
                if (creative ? isCreativeApplicableEffect(id) : isSelectableEffect(id)) {
                    count++;
                }
            }
            return count;
        }
        if (slotId == 5) {
            int count = 0;
            for (ResourceLocation id : criteria.getSelectedImmuneEffects()) {
                if (creative ? isCreativeApplicableEffect(id) : isSelectableEffect(id)) {
                    count++;
                }
            }
            return count;
        }
        return 0;
    }

    private static Component getSlotName(int slotId) {
        return switch (slotId) {
            case 0 -> Component.translatable("quartz_flower_helper.slot.0");
            case 1 -> Component.translatable("quartz_flower_helper.slot.1");
            case 2 -> Component.translatable("quartz_flower_helper.slot.2");
            case 4 -> Component.translatable("quartz_flower_helper.slot.4");
            case 5 -> Component.translatable("quartz_flower_helper.slot.5");
            default -> Component.translatable("quartz_flower_helper.slot.unknown", slotId);
        };
    }

    private void resetInFlightState() {
        ackTracker.reset();
        expectedMaterialItem = null;
    }

    private static String getItemStackFingerprint(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "";
        ResourceLocation itemId = ForgeRegistries.ITEMS.getKey(stack.getItem());
        CompoundTag tag = stack.getTag();
        return String.valueOf(itemId) + "|" + stack.getCount() + "|" + (tag == null ? "" : tag);
    }

    public static boolean isSelectableAttribute(ResourceLocation id) {
        if (id == null) return false;
        Attribute attr = ForgeRegistries.ATTRIBUTES.getValue(id);
        if (attr == null) return false;
        if (ArtificialFlower.Helper.attributePool != null && !ArtificialFlower.Helper.attributePool.isEmpty()) {
            return ArtificialFlower.Helper.attributePool.contains(attr);
        }
        return !ArtificialFlower.attributeBlackList.contains(id);
    }

    public static boolean isSelectableEffect(ResourceLocation id) {
        if (id == null) return false;
        MobEffect effect = ForgeRegistries.MOB_EFFECTS.getValue(id);
        if (effect == null) return false;
        if (ArtificialFlower.Helper.allEffectPool != null && !ArtificialFlower.Helper.allEffectPool.isEmpty()) {
            return ArtificialFlower.Helper.allEffectPool.contains(effect);
        }
        String idStr = id.toString();
        return !ArtificialFlower.effectBlackList.contains(id) && !idStr.contains("flight") && !idStr.contains("fly");
    }

    public static boolean isServerClearedAttribute(ResourceLocation id) {
        return id != null && ArtificialFlower.attributeBlackList.contains(id);
    }

    public static boolean isServerClearedEffect(ResourceLocation id) {
        return id != null && ArtificialFlower.effectBlackList.contains(id);
    }

    public static boolean isAttributeDisabled(ResourceLocation id) {
        return id != null && ForgeRegistries.ATTRIBUTES.getValue(id) != null && !isSelectableAttribute(id);
    }

    public static boolean isEffectDisabled(ResourceLocation id) {
        return id != null && ForgeRegistries.MOB_EFFECTS.getValue(id) != null && !isSelectableEffect(id);
    }

    public static boolean isCreativeApplicableAttribute(ResourceLocation id) {
        return id != null && ForgeRegistries.ATTRIBUTES.getValue(id) != null && !isServerClearedAttribute(id);
    }

    public static boolean isCreativeApplicableEffect(ResourceLocation id) {
        return id != null && ForgeRegistries.MOB_EFFECTS.getValue(id) != null && !isServerClearedEffect(id);
    }

    private Set<ResourceLocation> getValidSelectedAttributes() {
        Set<ResourceLocation> valid = new HashSet<>();
        for (ResourceLocation id : criteria.getSelectedAttributes()) {
            if (isSelectableAttribute(id)) {
                valid.add(id);
            }
        }
        return valid;
    }

    private Set<ResourceLocation> getValidSelectedProvideEffects() {
        Set<ResourceLocation> valid = new HashSet<>();
        for (ResourceLocation id : criteria.getSelectedProvideEffects()) {
            if (isSelectableEffect(id)) {
                valid.add(id);
            }
        }
        return valid;
    }

    private Set<ResourceLocation> getValidSelectedImmuneEffects() {
        Set<ResourceLocation> valid = new HashSet<>();
        for (ResourceLocation id : criteria.getSelectedImmuneEffects()) {
            if (isSelectableEffect(id)) {
                valid.add(id);
            }
        }
        return valid;
    }

    private void completeInFlightRoll(ArtificialFlowerScreen screen, CompoundTag flowerTag) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            resetInFlightState();
            return;
        }

        resetInFlightState();
        checkTargetsAndPrune(flowerTag, player);
        if (activeSlots.isEmpty()) {
            stopAll();
            return;
        }
        int interval = AutoRollConfig.getInstance().rollIntervalTicks;
        if (interval > 0) {
            dispatchCooldownTicks = interval;
        } else {
            dispatchCooldownTicks = 0;
            tryDispatchNextRoll(screen);
        }
    }

    private Slot getMaterialSlot(ArtificialFlowerMenu menu, int slotIndex) {
        if (menu == null || slotIndex < 0 || slotIndex >= menu.slots.size()) return null;
        return menu.slots.get(slotIndex);
    }

    private boolean hasMaterialSlots(ArtificialFlowerMenu menu) {
        return getMaterialSlot(menu, ATTRIBUTE_MATERIAL_SLOT) != null
                && getMaterialSlot(menu, EFFECT_MATERIAL_SLOT) != null;
    }

    private int findHeldFlowerMenuSlot(ArtificialFlowerMenu menu, LocalPlayer player) {
        if (player == null || !player.getMainHandItem().is(EnigmaticAddonItems.ARTIFICIAL_FLOWER)) {
            return -1;
        }
        Inventory inventory = player.getInventory();
        int selected = inventory.selected;
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot s = menu.slots.get(i);
            if (s.container == inventory && s.getContainerSlot() == selected && s.getItem().is(EnigmaticAddonItems.ARTIFICIAL_FLOWER)) {
                return i;
            }
        }
        return -1;
    }

    public void toggleSlot(int slotId) {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof ArtificialFlowerScreen screen) || mc.player == null) return;

        if (activeSlots.contains(slotId)) {
            activeSlots.remove(slotId);
            slotGraceTimers.remove(slotId);
            slotRollCounts.remove(slotId);
            FlowerNotificationManager.warning(Component.translatable("quartz_flower_helper.msg.stopped_slot", getSlotName(slotId)).withStyle(ChatFormatting.YELLOW));
            if (activeSlots.isEmpty()) {
                stopAll();
            } else if (isRolling && !ackTracker.isAwaitingResponse() && dispatchCooldownTicks <= 0) {
                tryDispatchNextRoll(screen);
            }
            return;
        }

        int flowerMenuSlot = findHeldFlowerMenuSlot(screen.getMenu(), mc.player);
        if (flowerMenuSlot == -1) {
            FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.mainhand_required").withStyle(ChatFormatting.RED));
            return;
        }

        Set<ResourceLocation> validAttrs = isAttributeSlot(slotId) ? getValidSelectedAttributes() : Set.of();
        Set<ResourceLocation> validProvide = slotId == 4 || slotId == 5 ? getValidSelectedProvideEffects() : Set.of();
        Set<ResourceLocation> validImmune = slotId == 4 || slotId == 5 ? getValidSelectedImmuneEffects() : Set.of();

        if (isAttributeSlot(slotId) && validAttrs.isEmpty()) {
            FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.select_attr_first").withStyle(ChatFormatting.RED));
            return;
        }
        if (slotId == 4 && validProvide.isEmpty()) {
            FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.select_provide_first").withStyle(ChatFormatting.RED));
            return;
        }
        if (slotId == 5 && validImmune.isEmpty()) {
            FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.select_immune_first").withStyle(ChatFormatting.RED));
            return;
        }

        if (isAttributeSlot(slotId)) {
            double low = Math.min(criteria.getMinAttrPercent(), criteria.getMaxAttrPercent());
            double high = Math.max(criteria.getMinAttrPercent(), criteria.getMaxAttrPercent());
            if (!Double.isFinite(low) || !Double.isFinite(high)) {
                FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.invalid_range").withStyle(ChatFormatting.RED));
                return;
            }
            int maxLimit = ArtificialFlower.randomAttributeMaxModifier.getValue().asPercentage();
            if (maxLimit > 0 && (low < -maxLimit || high > maxLimit)) {
                FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.range_out_of_bounds", maxLimit).withStyle(ChatFormatting.RED));
                return;
            }
            int minInt = (int) Math.ceil(low);
            int maxInt = (int) Math.floor(high);
            if (minInt == 0 && maxInt == 0) {
                FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.invalid_zero_range").withStyle(ChatFormatting.RED));
                return;
            }
            if (minInt > maxInt) {
                FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.invalid_no_integer_in_range",
                        PERCENT_MSG_FORMAT.format(low), PERCENT_MSG_FORMAT.format(high)).withStyle(ChatFormatting.RED));
                return;
            }
        }

        CompoundTag tag = screen.getMenu().slots.get(flowerMenuSlot).getItem().getTag();

        if (slotId == 4 || slotId == 5) {
            boolean otherSlotActive = (slotId == 4 && activeSlots.contains(5)) || (slotId == 5 && activeSlots.contains(4));
            if (otherSlotActive) {
                if (validProvide.size() == 1
                        && validImmune.size() == 1
                        && validProvide.equals(validImmune)) {
                    FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.effect_conflict_both").withStyle(ChatFormatting.RED));
                    return;
                }
            } else {
                String otherKey = slotId == 4 ? "PotionEffect1" : "PotionEffect0";
                Set<ResourceLocation> targetSet = slotId == 4 ? validProvide : validImmune;
                if (tag != null && tag.contains(otherKey)) {
                    ResourceLocation otherEffectId = ResourceLocation.tryParse(tag.getString(otherKey));
                    if (otherEffectId != null && targetSet.size() == 1 && targetSet.contains(otherEffectId)) {
                        FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.effect_conflict_existing").withStyle(ChatFormatting.RED));
                        return;
                    }
                }
            }
        }

        if (isTargetReached(tag, slotId)) {
            mc.player.playSound(SoundEvents.PLAYER_LEVELUP, 1.0f, 1.2f);
            FlowerNotificationManager.success(Component.translatable("quartz_flower_helper.msg.already_reached", getSlotName(slotId)).withStyle(ChatFormatting.GOLD));
            return;
        }

        activeSlots.add(slotId);
        slotRollCounts.put(slotId, 0);
        FlowerNotificationManager.info(Component.translatable("quartz_flower_helper.msg.started_slot", getSlotName(slotId)).withStyle(ChatFormatting.GREEN));

        if (!isRolling) {
            isRolling = true;
            activeContainerId = screen.getMenu().containerId;
            lastRolledSlot = -1;
            dispatchCooldownTicks = 0;
            resetInFlightState();
            slotGraceTimers.clear();
            tryDispatchNextRoll(screen);
        } else if (!ackTracker.isAwaitingResponse() && dispatchCooldownTicks <= 0) {
            tryDispatchNextRoll(screen);
        }
    }

    /**
     * Creative-mode Ctrl+Right-Click shortcut: picks a random attribute/effect directly from
     * the player's selected targets (including disabled ones if checked) and writes the modified
     * flower NBT through the vanilla creative inventory slot packet (ServerboundSetCreativeModeSlotPacket).
     */
    public void creativeDirectRollSlot(int slotId) {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof ArtificialFlowerScreen) || mc.player == null || mc.gameMode == null) return;
        if (!mc.player.isCreative()) {
            toggleSlot(slotId);
            return;
        }

        if (activeSlots.remove(slotId)) {
            slotGraceTimers.remove(slotId);
            slotRollCounts.remove(slotId);
            if (activeSlots.isEmpty()) {
                stopAll();
            }
        }

        LocalPlayer player = mc.player;
        ItemStack flowerStack;
        int creativeInventorySlot;
        if (player.getMainHandItem().is(EnigmaticAddonItems.ARTIFICIAL_FLOWER)) {
            flowerStack = player.getMainHandItem();
            creativeInventorySlot = InventoryMenu.USE_ROW_SLOT_START + player.getInventory().selected;
        } else if (player.getOffhandItem().is(EnigmaticAddonItems.ARTIFICIAL_FLOWER)) {
            flowerStack = player.getOffhandItem();
            creativeInventorySlot = InventoryMenu.SHIELD_SLOT;
        } else {
            FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.mainhand_required").withStyle(ChatFormatting.RED));
            return;
        }

        ItemStack updatedFlower = flowerStack.copy();
        Component appliedDetail;

        if (isAttributeSlot(slotId)) {
            List<ResourceLocation> candidates = new ArrayList<>();
            for (ResourceLocation id : criteria.getSelectedAttributes()) {
                if (isCreativeApplicableAttribute(id)) {
                    candidates.add(id);
                }
            }
            if (candidates.isEmpty()) {
                FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.select_attr_first").withStyle(ChatFormatting.RED));
                return;
            }

            double low = Math.min(criteria.getMinAttrPercent(), criteria.getMaxAttrPercent());
            double high = Math.max(criteria.getMinAttrPercent(), criteria.getMaxAttrPercent());
            if (!Double.isFinite(low) || !Double.isFinite(high) || Math.abs(low) > 100000.0 || Math.abs(high) > 100000.0) {
                FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.invalid_range").withStyle(ChatFormatting.RED));
                return;
            }
            if (low == 0.0 && high == 0.0) {
                FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.invalid_zero_range").withStyle(ChatFormatting.RED));
                return;
            }

            Double chosenPercent = RollAckTracker.pickRandomCreativePercent(low, high, () -> player.getRandom().nextDouble());
            if (chosenPercent == null) {
                FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.invalid_range").withStyle(ChatFormatting.RED));
                return;
            }

            ResourceLocation chosenId = candidates.get(player.getRandom().nextInt(candidates.size()));
            Attribute chosenAttr = ForgeRegistries.ATTRIBUTES.getValue(chosenId);
            if (chosenAttr == null) return;

            double amount = Math.round(chosenPercent * 100.0) / 10000.0;
            int attrIndex = slotId + 1;
            AttributeModifier modifier = new AttributeModifier("ArtificialFlower" + attrIndex, amount, AttributeModifier.Operation.MULTIPLY_BASE);
            ArtificialFlower.Helper.setAttribute(updatedFlower, attrIndex, chosenAttr, modifier);

            String sign = chosenPercent > 0 ? "+" : "";
            appliedDetail = Component.translatable(chosenAttr.getDescriptionId())
                    .append(Component.literal(" " + sign + PERCENT_MSG_FORMAT.format(chosenPercent) + "%"));
        } else if (slotId == 4 || slotId == 5) {
            Set<ResourceLocation> rawTargets = slotId == 4
                    ? criteria.getSelectedProvideEffects()
                    : criteria.getSelectedImmuneEffects();
            List<ResourceLocation> candidates = new ArrayList<>();
            for (ResourceLocation id : rawTargets) {
                if (isCreativeApplicableEffect(id)) {
                    candidates.add(id);
                }
            }
            if (candidates.isEmpty()) {
                FlowerNotificationManager.error(Component.translatable(
                        slotId == 4 ? "quartz_flower_helper.msg.select_provide_first" : "quartz_flower_helper.msg.select_immune_first"
                ).withStyle(ChatFormatting.RED));
                return;
            }

            String otherKey = slotId == 4 ? "PotionEffect1" : "PotionEffect0";
            CompoundTag tag = updatedFlower.getTag();
            if (tag != null && tag.contains(otherKey)) {
                ResourceLocation otherEffectId = ResourceLocation.tryParse(tag.getString(otherKey));
                if (otherEffectId != null) {
                    if (candidates.size() == 1 && candidates.get(0).equals(otherEffectId)) {
                        FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.effect_conflict_existing").withStyle(ChatFormatting.RED));
                        return;
                    }
                    candidates.remove(otherEffectId);
                }
            }

            ResourceLocation chosenId = candidates.get(player.getRandom().nextInt(candidates.size()));
            MobEffect chosenEffect = ForgeRegistries.MOB_EFFECTS.getValue(chosenId);
            if (chosenEffect == null) return;

            ArtificialFlower.Helper.setEffect(updatedFlower, slotId - 4, chosenEffect);
            appliedDetail = Component.translatable(chosenEffect.getDescriptionId());
        } else {
            return;
        }

        // Apply locally and sync via vanilla creative slot packet (same mechanism as saved hotbar load)
        player.inventoryMenu.getSlot(creativeInventorySlot).setByPlayer(updatedFlower.copy());
        mc.gameMode.handleCreativeModeItemAdd(updatedFlower, creativeInventorySlot);

        player.playSound(SoundEvents.PLAYER_LEVELUP, 1.0f, 1.2f);
        FlowerNotificationManager.success(Component.translatable("quartz_flower_helper.msg.creative_applied", getSlotName(slotId), appliedDetail)
                .withStyle(ChatFormatting.GOLD));
    }

    public void stopAll() {
        isRolling = false;
        activeContainerId = -1;
        lastRolledSlot = -1;
        dispatchCooldownTicks = 0;
        resetInFlightState();
        slotGraceTimers.clear();
        slotRollCounts.clear();
        activeSlots.clear();
    }

    public void onScreenClose() {
        stopAll();
        FlowerNotificationManager.clear();
        AutoRollConfig.saveIfDirty();
    }

    private void pruneInvalidActiveSlots(CompoundTag flowerTag) {
        Set<ResourceLocation> validAttrs = getValidSelectedAttributes();
        Set<ResourceLocation> validProvide = getValidSelectedProvideEffects();
        Set<ResourceLocation> validImmune = getValidSelectedImmuneEffects();
        int maxLimit = ArtificialFlower.randomAttributeMaxModifier.getValue().asPercentage();
        boolean validRange = RollAckTracker.hasReachableNonZeroIntegerPercent(
                criteria.getMinAttrPercent(), criteria.getMaxAttrPercent(), maxLimit);

        for (int slotId : new ArrayList<>(activeSlots)) {
            boolean invalid = false;
            if (isAttributeSlot(slotId)) {
                if (validAttrs.isEmpty() || !validRange) {
                    invalid = true;
                }
            } else if (slotId == 4) {
                if (validProvide.isEmpty()) {
                    invalid = true;
                }
            } else if (slotId == 5) {
                if (validImmune.isEmpty()) {
                    invalid = true;
                }
            }

            if (invalid) {
                activeSlots.remove(slotId);
                slotGraceTimers.remove(slotId);
                slotRollCounts.remove(slotId);
                FlowerNotificationManager.warning(Component.translatable("quartz_flower_helper.msg.criteria_cleared_stopped", getSlotName(slotId)).withStyle(ChatFormatting.YELLOW));
            }
        }

        if (activeSlots.contains(4) && !activeSlots.contains(5) && flowerTag != null && flowerTag.contains("PotionEffect1")) {
            ResourceLocation immuneId = ResourceLocation.tryParse(flowerTag.getString("PotionEffect1"));
            if (immuneId != null && validProvide.size() == 1 && validProvide.contains(immuneId)) {
                activeSlots.remove(4);
                slotGraceTimers.remove(4);
                slotRollCounts.remove(4);
                FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.effect_conflict_existing").withStyle(ChatFormatting.RED));
            }
        }

        if (activeSlots.contains(5) && !activeSlots.contains(4) && flowerTag != null && flowerTag.contains("PotionEffect0")) {
            ResourceLocation provideId = ResourceLocation.tryParse(flowerTag.getString("PotionEffect0"));
            if (provideId != null && validImmune.size() == 1 && validImmune.contains(provideId)) {
                activeSlots.remove(5);
                slotGraceTimers.remove(5);
                slotRollCounts.remove(5);
                FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.effect_conflict_existing").withStyle(ChatFormatting.RED));
            }
        }
    }

    private void checkTargetsAndPrune(CompoundTag tag, LocalPlayer player) {
        Iterator<Integer> it = activeSlots.iterator();
        while (it.hasNext()) {
            int slotId = it.next();
            if (isTargetReached(tag, slotId)) {
                it.remove();
                slotGraceTimers.remove(slotId);
                slotRollCounts.remove(slotId);
                player.playSound(SoundEvents.PLAYER_LEVELUP, 1.0f, 1.2f);
                FlowerNotificationManager.success(Component.translatable("quartz_flower_helper.msg.target_reached", getSlotName(slotId)).withStyle(ChatFormatting.GOLD));
            }
        }
        pruneInvalidActiveSlots(tag);
    }

    public void onScreenTick(ArtificialFlowerScreen screen) {
        AutoRollConfig.tick();
        if (!isRolling || activeSlots.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        boolean isCreative = mc.player.isCreative();

        ArtificialFlowerMenu menu = screen.getMenu();
        if (activeContainerId != -1 && menu.containerId != activeContainerId) {
            stopAll();
            return;
        }
        if (!hasMaterialSlots(menu)) {
            FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.menu_layout_invalid").withStyle(ChatFormatting.RED));
            stopAll();
            return;
        }
        int flowerMenuSlot = findHeldFlowerMenuSlot(menu, mc.player);
        if (flowerMenuSlot == -1) {
            FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.mainhand_required").withStyle(ChatFormatting.RED));
            stopAll();
            return;
        }

        CompoundTag currentTag = menu.slots.get(flowerMenuSlot).getItem().getTag();
        pruneInvalidActiveSlots(currentTag);
        if (activeSlots.isEmpty()) {
            stopAll();
            return;
        }

        if (!isCreative) {
            List<Integer> expiredSlots = new ArrayList<>();

            for (int slotId : new ArrayList<>(activeSlots)) {
                if (isMaterialAvailable(menu, slotId)) {
                    slotGraceTimers.remove(slotId);
                } else {
                    int timer = slotGraceTimers.getOrDefault(slotId, MATERIAL_BUFFER_TICKS);
                    timer--;
                    if (timer <= 0) {
                        expiredSlots.add(slotId);
                        slotGraceTimers.remove(slotId);
                    } else {
                        slotGraceTimers.put(slotId, timer);
                    }
                }
            }

            if (!expiredSlots.isEmpty()) {
                boolean playedSound = false;
                for (int slotId : expiredSlots) {
                    activeSlots.remove(slotId);
                    slotRollCounts.remove(slotId);
                    boolean isAttr = isAttributeSlot(slotId);
                    Component materialName = Component.translatable(isAttr ? "quartz_flower_helper.material.lapis" : "quartz_flower_helper.material.quartz");
                    FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.out_of_material", materialName, getSlotName(slotId)).withStyle(ChatFormatting.RED));
                    if (!playedSound) {
                        mc.player.playSound(SoundEvents.NOTE_BLOCK_BASS.get(), 1.0f, 0.6f);
                        playedSound = true;
                    }
                }
                if (activeSlots.isEmpty()) {
                    stopAll();
                    return;
                }
            }
        } else {
            slotGraceTimers.clear();
        }

        if (ackTracker.isAwaitingResponse()) {
            RollAckTracker.TickAction action = ackTracker.onScreenTick(Util.getMillis());
            switch (action) {
                case SCHEDULE_DRAIN_PROBE -> {
                    int epoch = ackTracker.getInFlightEpoch();
                    mc.tell(() -> ackTracker.onPacketQueueDrained(epoch));
                }
                case COMPLETE_SAME_RESULT_ROLL -> completeInFlightRoll(screen, currentTag);
                case WATCHDOG_TIMEOUT -> {
                    resetInFlightState();
                    checkTargetsAndPrune(currentTag, mc.player);
                    if (activeSlots.isEmpty()) {
                        stopAll();
                        return;
                    }
                    tryDispatchNextRoll(screen);
                }
                case NONE -> {
                }
            }
        } else {
            if (dispatchCooldownTicks > 0) {
                dispatchCooldownTicks--;
            }
            if (dispatchCooldownTicks <= 0) {
                tryDispatchNextRoll(screen);
            }
        }
    }

    public void onContainerSetSlot(ClientboundContainerSetSlotPacket packet) {
        if (!isRolling || activeSlots.isEmpty() || !ackTracker.isAwaitingResponse()) return;
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof ArtificialFlowerScreen screen) || mc.player == null) return;
        if (packet.getContainerId() != mc.player.containerMenu.containerId) return;
        if (activeContainerId != -1 && packet.getContainerId() != activeContainerId) return;

        ItemStack stack = packet.getItem();
        if (packet.getSlot() == ackTracker.getExpectedFlowerMenuSlot() && stack.is(EnigmaticAddonItems.ARTIFICIAL_FLOWER)) {
            if (ackTracker.onFlowerSlotPacket(packet.getSlot(), getItemStackFingerprint(stack)) == RollAckTracker.PacketAction.COMPLETE_ROLL) {
                completeInFlightRoll(screen, stack.getTag());
            }
            return;
        }

        if (!mc.player.isCreative() && packet.getSlot() == ackTracker.getExpectedMaterialSlot()) {
            boolean isExpectedOrEmpty = stack.isEmpty() || (expectedMaterialItem != null && stack.is(expectedMaterialItem));
            ackTracker.onMaterialSlotPacket(packet.getSlot(), isExpectedOrEmpty, stack.getCount(), Util.getMillis());
        }
    }

    public void onContainerSetContent(ClientboundContainerSetContentPacket packet) {
        if (!isRolling || activeSlots.isEmpty() || !ackTracker.isAwaitingResponse()) return;
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof ArtificialFlowerScreen screen) || mc.player == null) return;
        if (packet.getContainerId() != mc.player.containerMenu.containerId) return;
        if (activeContainerId != -1 && packet.getContainerId() != activeContainerId) return;

        List<ItemStack> items = packet.getItems();
        int matSlot = ackTracker.getExpectedMaterialSlot();
        boolean hasMatSlot = !mc.player.isCreative() && matSlot >= 0 && matSlot < items.size();
        boolean matOk = false;
        int matCount = 0;
        if (hasMatSlot) {
            ItemStack matStack = items.get(matSlot);
            matOk = matStack.isEmpty() || (expectedMaterialItem != null && matStack.is(expectedMaterialItem));
            matCount = matStack.getCount();
        }

        int flowerSlot = ackTracker.getExpectedFlowerMenuSlot();
        if (flowerSlot < 0) {
            flowerSlot = findHeldFlowerMenuSlot(screen.getMenu(), mc.player);
        }
        boolean hasFlowerSlot = flowerSlot >= 0 && flowerSlot < items.size() && items.get(flowerSlot).is(EnigmaticAddonItems.ARTIFICIAL_FLOWER);
        ItemStack flowerStack = hasFlowerSlot ? items.get(flowerSlot) : ItemStack.EMPTY;
        String flowerFp = hasFlowerSlot ? getItemStackFingerprint(flowerStack) : null;

        if (ackTracker.onContainerContentPacket(hasMatSlot, matOk, matCount, hasFlowerSlot, flowerFp, Util.getMillis()) == RollAckTracker.PacketAction.COMPLETE_ROLL) {
            completeInFlightRoll(screen, flowerStack.getTag());
        }
    }

    private boolean isTargetReached(CompoundTag tag, int slotId) {
        if (tag == null) return false;

        if (isAttributeSlot(slotId)) {
            Set<ResourceLocation> validAttrs = getValidSelectedAttributes();
            if (validAttrs.isEmpty()) return false;

            String attrIdKey = "AttributeId" + (slotId + 1);
            String attrModifierKey = "AttributeModifier" + (slotId + 1);

            if (!tag.contains(attrIdKey) || !tag.contains(attrModifierKey)) return false;

            ResourceLocation attrId = ResourceLocation.tryParse(tag.getString(attrIdKey));
            if (attrId == null || !validAttrs.contains(attrId)) {
                return false;
            }

            CompoundTag modTag = tag.getCompound(attrModifierKey);
            double amount = RollAckTracker.roundModifierPercent(modTag.getDouble("Amount"));
            double low = Math.min(criteria.getMinAttrPercent(), criteria.getMaxAttrPercent());
            double high = Math.max(criteria.getMinAttrPercent(), criteria.getMaxAttrPercent());
            if (!RollAckTracker.hasReachableNonZeroIntegerPercent(low, high, 0)) return false;
            return amount >= low && amount <= high;
        } else if (slotId == 4) {
            String effectKey = "PotionEffect0";
            if (!tag.contains(effectKey)) return false;

            ResourceLocation effectId = ResourceLocation.tryParse(tag.getString(effectKey));
            if (effectId == null) return false;
            Set<ResourceLocation> validProvide = getValidSelectedProvideEffects();
            return !validProvide.isEmpty() && validProvide.contains(effectId);
        } else if (slotId == 5) {
            String effectKey = "PotionEffect1";
            if (!tag.contains(effectKey)) return false;

            ResourceLocation effectId = ResourceLocation.tryParse(tag.getString(effectKey));
            if (effectId == null) return false;
            Set<ResourceLocation> validImmune = getValidSelectedImmuneEffects();
            return !validImmune.isEmpty() && validImmune.contains(effectId);
        }

        return false;
    }

    private void tryDispatchNextRoll(ArtificialFlowerScreen screen) {
        if (!isRolling || activeSlots.isEmpty() || ackTracker.isAwaitingResponse()) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.gameMode == null) return;

        ArtificialFlowerMenu menu = screen.getMenu();
        int flowerMenuSlot = findHeldFlowerMenuSlot(menu, player);
        if (flowerMenuSlot == -1) {
            FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.mainhand_required").withStyle(ChatFormatting.RED));
            stopAll();
            return;
        }

        pruneInvalidActiveSlots(menu.slots.get(flowerMenuSlot).getItem().getTag());
        if (activeSlots.isEmpty()) {
            stopAll();
            return;
        }

        Integer targetSlot = getNextReadySlot(menu);
        if (targetSlot == null) return;

        boolean isCreative = player.isCreative();
        int materialSlotIndex = -1;
        int requiredCount = -1;
        int expectedMatCount = -1;

        if (!isCreative) {
            boolean isAttr = isAttributeSlot(targetSlot);
            Item requiredItem = isAttr ? Items.LAPIS_LAZULI : Items.QUARTZ;
            requiredCount = isAttr ? (menu.costMode == 0 ? 2 : menu.costMode == 1 ? 4 : 8) : 4;
            materialSlotIndex = isAttr ? ATTRIBUTE_MATERIAL_SLOT : EFFECT_MATERIAL_SLOT;
            Slot materialSlot = getMaterialSlot(menu, materialSlotIndex);
            if (materialSlot == null) {
                FlowerNotificationManager.error(Component.translatable("quartz_flower_helper.msg.menu_layout_invalid").withStyle(ChatFormatting.RED));
                stopAll();
                return;
            }

            if (!isMaterialAvailable(menu, targetSlot)) return;

            while (true) {
                ItemStack matStack = materialSlot.getItem();
                int curCount = matStack.is(requiredItem) ? matStack.getCount() : 0;
                if (curCount >= requiredCount) break;
                if (!matStack.isEmpty() && !matStack.is(requiredItem)) return;

                int invSlot = findItemSlot(menu, requiredItem, matStack);
                if (invSlot == -1) return;

                mc.gameMode.handleInventoryMouseClick(menu.containerId, invSlot, 0, ClickType.QUICK_MOVE, player);

                ItemStack afterStack = materialSlot.getItem();
                int afterCount = afterStack.is(requiredItem) ? afterStack.getCount() : 0;
                if (afterCount <= curCount) return;
            }

            expectedMatCount = materialSlot.getItem().getCount() - requiredCount;
            expectedMaterialItem = requiredItem;
        } else {
            expectedMaterialItem = null;
        }

        ackTracker.beginRoll(
                isCreative,
                flowerMenuSlot,
                getItemStackFingerprint(menu.slots.get(flowerMenuSlot).getItem()),
                materialSlotIndex,
                requiredCount,
                expectedMatCount
        );
        lastRolledSlot = targetSlot;
        slotRollCounts.merge(targetSlot, 1, Integer::sum);
        mc.gameMode.handleInventoryButtonClick(menu.containerId, targetSlot);
    }

    private Integer getNextReadySlot(ArtificialFlowerMenu menu) {
        if (activeSlots.isEmpty()) return null;
        Minecraft mc = Minecraft.getInstance();
        boolean isCreative = mc.player != null && mc.player.isCreative();
        List<Integer> slots = new ArrayList<>(activeSlots);
        int startIndex = 0;
        if (lastRolledSlot != -1) {
            int prevIdx = slots.indexOf(lastRolledSlot);
            if (prevIdx != -1) {
                startIndex = (prevIdx + 1) % slots.size();
            }
        }
        for (int i = 0; i < slots.size(); i++) {
            int candidate = slots.get((startIndex + i) % slots.size());
            if (isCreative || isMaterialAvailable(menu, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private boolean isMaterialAvailable(ArtificialFlowerMenu menu, int slotId) {
        boolean isAttr = isAttributeSlot(slotId);
        Item requiredItem = isAttr ? Items.LAPIS_LAZULI : Items.QUARTZ;
        int requiredCount = isAttr ? (menu.costMode == 0 ? 2 : menu.costMode == 1 ? 4 : 8) : 4;
        int materialSlotIndex = isAttr ? ATTRIBUTE_MATERIAL_SLOT : EFFECT_MATERIAL_SLOT;
        Slot materialSlot = getMaterialSlot(menu, materialSlotIndex);
        if (materialSlot == null) return false;

        int total = 0;
        ItemStack currentMaterialInSlot = materialSlot.getItem();
        if (currentMaterialInSlot.is(requiredItem)) {
            total += currentMaterialInSlot.getCount();
            if (total >= requiredCount) return true;
        }

        for (int i = 0; i < menu.slots.size(); i++) {
            Slot s = menu.slots.get(i);
            if (s.container instanceof Inventory && s.hasItem() && canSupplyMaterial(currentMaterialInSlot, s.getItem(), requiredItem)) {
                total += s.getItem().getCount();
                if (total >= requiredCount) return true;
            }
        }
        return false;
    }

    private static boolean canSupplyMaterial(ItemStack currentMaterialInSlot, ItemStack candidate, Item requiredItem) {
        if (!candidate.is(requiredItem)) return false;
        return currentMaterialInSlot.isEmpty() || ItemStack.isSameItemSameTags(currentMaterialInSlot, candidate);
    }

    private int findItemSlot(ArtificialFlowerMenu menu, Item targetItem, ItemStack currentMaterialInSlot) {
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot s = menu.slots.get(i);
            if (s.container instanceof Inventory && s.hasItem() && canSupplyMaterial(currentMaterialInSlot, s.getItem(), targetItem)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isAttributeSlot(int slotId) {
        return slotId >= 0 && slotId < 3;
    }
}
