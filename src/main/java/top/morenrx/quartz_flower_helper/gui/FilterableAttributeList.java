package top.morenrx.quartz_flower_helper.gui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;
import top.morenrx.quartz_flower_helper.config.AutoRollConfig;
import top.morenrx.quartz_flower_helper.controller.AutoRollManager;

import java.util.*;

public class FilterableAttributeList extends AbstractFilterableList {
    private final List<ResourceLocation> allAttributes = new ArrayList<>();

    public FilterableAttributeList(Minecraft mc, int width, int height, int top, int bottom, int itemHeight) {
        super(mc, width, height, top, bottom, itemHeight);
        reloadPool();
    }

    private static boolean isClientCreative() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.player.isCreative();
    }

    public static boolean isEntryBlocked(ResourceLocation id) {
        if (AutoRollManager.isServerClearedAttribute(id)) return true;
        return AutoRollManager.isAttributeDisabled(id) && !isClientCreative();
    }

    public void reloadPool() {
        allAttributes.clear();
        for (Attribute attr : ForgeRegistries.ATTRIBUTES.getValues()) {
            ResourceLocation id = ForgeRegistries.ATTRIBUTES.getKey(attr);
            if (id != null) {
                allAttributes.add(id);
            }
        }
        allAttributes.sort(Comparator.comparing(ResourceLocation::toString));
        rebuildEntries();
    }

    public List<ResourceLocation> getAllAttributes() {
        return allAttributes;
    }

    public int getSelectedCount() {
        Set<ResourceLocation> selected = AutoRollManager.INSTANCE.getCriteria().getSelectedAttributes();
        int count = 0;
        for (ResourceLocation id : allAttributes) {
            if (!isEntryBlocked(id) && selected.contains(id)) {
                count++;
            }
        }
        return count;
    }

    public static Map<String, Integer> collectAvailableModCounts() {
        Map<String, Integer> counts = new TreeMap<>();
        for (Attribute attr : ForgeRegistries.ATTRIBUTES.getValues()) {
            ResourceLocation id = ForgeRegistries.ATTRIBUTES.getKey(attr);
            if (id != null) {
                counts.merge(id.getNamespace(), 1, Integer::sum);
            }
        }
        return counts;
    }

    public static Set<String> collectAvailableMods() {
        return collectAvailableModCounts().keySet();
    }

    @Override
    public void clearSelection() {
        AutoRollManager.INSTANCE.getCriteria().getSelectedAttributes().clear();
        AutoRollConfig.requestSave();
        this.setScrollAmount(0.0);
        rebuildEntries();
    }

    @Override
    public void rebuildEntries() {
        this.clearEntries();
        List<ResourceLocation> filtered = new ArrayList<>();
        for (ResourceLocation id : allAttributes) {
            if (!modFilter.isEmpty() && !modFilter.contains(id.getNamespace())) {
                continue;
            }

            Attribute attr = ForgeRegistries.ATTRIBUTES.getValue(id);
            String localized = attr != null ? Component.translatable(attr.getDescriptionId()).getString() : "";
            String idStr = id.toString();

            boolean matches = currentFilter.isEmpty()
                    || idStr.toLowerCase(Locale.ROOT).contains(currentFilter.toLowerCase(Locale.ROOT))
                    || containsMatch(localized, currentFilter);

            if (matches) {
                filtered.add(id);
            }
        }

        Set<String> favs = AutoRollConfig.getInstance().favoriteAttributes;
        Set<ResourceLocation> selected = AutoRollManager.INSTANCE.getCriteria().getSelectedAttributes();

        // 4-Tier Sorting & Grouping:
        // Rank 0: 收藏 + 勾选
        // Rank 1: 仅收藏
        // Rank 2: 仅勾选
        // Rank 3: 未收藏未勾选 (按模组分组)
        List<ResourceLocation> pinned = new ArrayList<>();
        Map<String, List<ResourceLocation>> byMod = new TreeMap<>();

        for (ResourceLocation id : filtered) {
            boolean blocked = isEntryBlocked(id);
            boolean isFav = !blocked && favs.contains(id.toString());
            boolean isSel = !blocked && selected.contains(id);
            if (isFav || isSel) {
                pinned.add(id);
            } else {
                byMod.computeIfAbsent(id.getNamespace(), k -> new ArrayList<>()).add(id);
            }
        }

        // Sort pinned items
        pinned.sort((a, b) -> {
            boolean favA = favs.contains(a.toString());
            boolean favB = favs.contains(b.toString());
            boolean selA = selected.contains(a);
            boolean selB = selected.contains(b);

            int rankA = (favA && selA) ? 0 : (favA ? 1 : (selA ? 2 : 3));
            int rankB = (favB && selB) ? 0 : (favB ? 1 : (selB ? 2 : 3));
            if (rankA != rankB) return Integer.compare(rankA, rankB);

            Attribute attrA = ForgeRegistries.ATTRIBUTES.getValue(a);
            Attribute attrB = ForgeRegistries.ATTRIBUTES.getValue(b);
            String nameA = attrA != null ? Component.translatable(attrA.getDescriptionId()).getString() : a.toString();
            String nameB = attrB != null ? Component.translatable(attrB.getDescriptionId()).getString() : b.toString();
            return nameA.compareToIgnoreCase(nameB);
        });

        if (!pinned.isEmpty()) {
            this.addEntry(new SeparatorEntry(Component.translatable("quartz_flower_helper.list.pinned"), true));
            for (ResourceLocation id : pinned) {
                Attribute attr = ForgeRegistries.ATTRIBUTES.getValue(id);
                this.addEntry(new ItemEntry(id, attr));
            }
        }

        for (Map.Entry<String, List<ResourceLocation>> entry : byMod.entrySet()) {
            String modId = entry.getKey();
            String modName = ModList.get().getModContainerById(modId)
                    .map(c -> c.getModInfo().getDisplayName())
                    .orElse(modId);

            this.addEntry(new SeparatorEntry(Component.literal("◆ " + modName)));
            List<ResourceLocation> list = entry.getValue();
            list.sort((a, b) -> {
                Attribute attrA = ForgeRegistries.ATTRIBUTES.getValue(a);
                Attribute attrB = ForgeRegistries.ATTRIBUTES.getValue(b);
                String nameA = attrA != null ? Component.translatable(attrA.getDescriptionId()).getString() : a.toString();
                String nameB = attrB != null ? Component.translatable(attrB.getDescriptionId()).getString() : b.toString();
                return nameA.compareToIgnoreCase(nameB);
            });

            for (ResourceLocation id : list) {
                Attribute attr = ForgeRegistries.ATTRIBUTES.getValue(id);
                this.addEntry(new ItemEntry(id, attr));
            }
        }

        this.setScrollAmount(Math.max(0.0, Math.min(this.getScrollAmount(), this.getMaxScroll())));
    }

    @Override
    protected void renderItemTooltip(GuiGraphics guiGraphics, AbstractItemEntry item, int mouseX, int mouseY) {
        if (item instanceof ItemEntry attrItem) {
            List<Component> tooltip = new ArrayList<>();

            String modName = ModList.get().getModContainerById(attrItem.attributeId.getNamespace())
                    .map(c -> c.getModInfo().getDisplayName())
                    .orElse(attrItem.attributeId.getNamespace());

            // 第一行: 属性名
            tooltip.add(attrItem.displayName.copy().withStyle(attrItem.disabled ? ChatFormatting.GRAY : ChatFormatting.WHITE));

            if (attrItem.serverCleared) {
                tooltip.add(Component.translatable("quartz_flower_helper.tooltip.attr_disabled_cleared").withStyle(ChatFormatting.RED));
            } else if (attrItem.disabled) {
                tooltip.add(Component.translatable("quartz_flower_helper.tooltip.attr_disabled").withStyle(ChatFormatting.RED));
            }

            // 第二行: ID (DARK_GRAY)
            tooltip.add(Component.literal(attrItem.attributeId.toString()).withStyle(ChatFormatting.DARK_GRAY));

            // 第三行: 模组名 (BLUE, ITALIC)
            tooltip.add(Component.literal(modName).withStyle(ChatFormatting.BLUE, ChatFormatting.ITALIC));

            guiGraphics.renderComponentTooltip(minecraft.font, tooltip, mouseX, mouseY);
        }
    }

    public class ItemEntry extends AbstractItemEntry {
        public final ResourceLocation attributeId;
        public final Attribute attribute;
        public final Component displayName;
        public final Component listDisplayName;
        public final boolean disabled;
        public final boolean serverCleared;

        public ItemEntry(ResourceLocation attributeId, Attribute attribute) {
            this.attributeId = attributeId;
            this.attribute = attribute;
            this.serverCleared = AutoRollManager.isServerClearedAttribute(attributeId);
            this.disabled = AutoRollManager.isAttributeDisabled(attributeId);
            if (attribute != null) {
                this.displayName = Component.translatable(attribute.getDescriptionId());
            } else {
                this.displayName = Component.literal(attributeId.getPath());
            }
            this.listDisplayName = (disabled || serverCleared)
                    ? this.displayName.copy().append(Component.translatable("quartz_flower_helper.list.disabled_suffix").withStyle(ChatFormatting.RED))
                    : this.displayName;
        }

        @Override
        public boolean isSelectionBlocked() {
            return serverCleared || (disabled && !isClientCreative());
        }

        @Override
        public Component getDisplayName() {
            return listDisplayName;
        }

        @Override
        public boolean isSelected() {
            return !isSelectionBlocked() && AutoRollManager.INSTANCE.getCriteria().getSelectedAttributes().contains(attributeId);
        }

        @Override
        public boolean isFavorite() {
            return !isSelectionBlocked() && AutoRollConfig.getInstance().favoriteAttributes.contains(attributeId.toString());
        }

        @Override
        public int getTextColor() {
            if (isSelectionBlocked()) {
                return 0xFF705050;
            }
            if (disabled) {
                return isSelected() ? 0xFFE5A040 : 0xFF8A5A5A;
            }
            return isSelected() ? 0xFFFFD700 : 0xFFAAAAAA;
        }

        @Override
        public void onToggleFavorite() {
            if (isSelectionBlocked()) return;
            String idStr = attributeId.toString();
            if (AutoRollConfig.getInstance().favoriteAttributes.contains(idStr)) {
                AutoRollConfig.getInstance().favoriteAttributes.remove(idStr);
            } else {
                AutoRollConfig.getInstance().favoriteAttributes.add(idStr);
            }
            AutoRollConfig.requestSave();
        }

        @Override
        public void onToggleSelection() {
            if (isSelectionBlocked()) return;
            Set<ResourceLocation> selected = AutoRollManager.INSTANCE.getCriteria().getSelectedAttributes();
            if (selected.contains(attributeId)) {
                selected.remove(attributeId);
            } else {
                selected.add(attributeId);
            }
            AutoRollConfig.requestSave();
        }
    }
}
