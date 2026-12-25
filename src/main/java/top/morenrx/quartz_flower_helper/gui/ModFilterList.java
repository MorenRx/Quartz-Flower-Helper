package top.morenrx.quartz_flower_helper.gui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public class ModFilterList extends AbstractSmoothScrollList<ModFilterList.Entry> {
    private final Set<String> selectedMods;
    private final Runnable onFilterChanged;
    private final int totalEntryCount;

    public ModFilterList(Minecraft mc, int width, int height, int top, int bottom, int itemHeight,
                         Map<String, Integer> detectedModCounts, Set<String> selectedMods, Runnable onFilterChanged) {
        super(mc, width, height, top, bottom, itemHeight);
        this.selectedMods = selectedMods;
        this.onFilterChanged = onFilterChanged;

        int total = 0;
        for (int count : detectedModCounts.values()) {
            total += Math.max(0, count);
        }
        this.totalEntryCount = total;

        // Entry 0: "全部" (All)
        this.addEntry(new AllEntry());

        Set<String> allMods = new TreeSet<>(detectedModCounts.keySet());
        allMods.addAll(selectedMods);

        // Sort mods: selected mods first, then "minecraft", then alphabetically by display name
        List<String> sortedMods = new ArrayList<>(allMods);
        sortedMods.sort((a, b) -> {
            boolean selA = selectedMods.contains(a);
            boolean selB = selectedMods.contains(b);
            if (selA != selB) return selA ? -1 : 1;
            if ("minecraft".equals(a)) return -1;
            if ("minecraft".equals(b)) return 1;
            String nameA = ModList.get().getModContainerById(a).map(c -> c.getModInfo().getDisplayName()).orElse(a);
            String nameB = ModList.get().getModContainerById(b).map(c -> c.getModInfo().getDisplayName()).orElse(b);
            return nameA.compareToIgnoreCase(nameB);
        });

        for (String modId : sortedMods) {
            this.addEntry(new ModItemEntry(modId, detectedModCounts.getOrDefault(modId, 0)));
        }
    }

    public void updatePosition(int top, int bottom) {
        this.y0 = top;
        this.y1 = bottom;
    }

    @Override
    protected int getBackgroundColor() {
        return 0xF8181818;
    }

    @Override
    protected int getBorderColor() {
        return 0xFF666666;
    }

    @Override
    protected int getScrollbarTrackColor() {
        return 0xFF111111;
    }

    public void renderHoverTooltip(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        if (hoveredEntry instanceof ModItemEntry modEntry) {
            List<Component> tooltip = new ArrayList<>();
            tooltip.add(Component.literal(modEntry.displayName).withStyle(ChatFormatting.GOLD));
            tooltip.add(Component.translatable("quartz_flower_helper.tooltip.mod_id", modEntry.modId).withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("quartz_flower_helper.tooltip.mod_entry_count", modEntry.entryCount).withStyle(ChatFormatting.DARK_GRAY));
            guiGraphics.renderComponentTooltip(minecraft.font, tooltip, mouseX, mouseY);
        } else if (hoveredEntry instanceof AllEntry) {
            guiGraphics.renderTooltip(minecraft.font, Component.translatable("quartz_flower_helper.tooltip.mod_all"), mouseX, mouseY);
        }
    }

    public abstract static class Entry extends AbstractSmoothScrollList.BaseEntry<Entry> {
    }

    public class AllEntry extends Entry {
        @Override
        public void render(@NotNull GuiGraphics guiGraphics, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean hovered, float partialTick) {
            if (top + height < y0 || top > y1) return;

            if (hovered && !ModFilterList.this.isDraggingScroll()) {
                guiGraphics.fill(x0 + 1, top, x1 - 5, top + height, 0x22FFFFFF);
            }

            boolean isChecked = selectedMods.isEmpty();
            int color = isChecked ? 0xFFFFD700 : 0xFFAAAAAA;
            String mark = isChecked ? "§a■ " : "§8□ ";
            Component text = Component.literal(mark).append(Component.translatable("quartz_flower_helper.mod.all"));

            int textY = top + (height - 9) / 2;
            guiGraphics.drawString(minecraft.font, text, left, textY, color, false);

            String countStr = String.valueOf(totalEntryCount);
            int countW = minecraft.font.width(countStr);
            guiGraphics.drawString(minecraft.font, countStr, x1 - 7 - countW, textY, 0xFF777777, false);
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            selectedMods.clear();
            AbstractConfigPanel.playButtonClickSound();
            if (onFilterChanged != null) onFilterChanged.run();
            return true;
        }
    }

    public class ModItemEntry extends Entry {
        public final String modId;
        public final String displayName;
        public final int entryCount;

        public ModItemEntry(String modId, int entryCount) {
            this.modId = modId;
            this.entryCount = entryCount;
            this.displayName = ModList.get().getModContainerById(modId)
                    .map(c -> c.getModInfo().getDisplayName())
                    .orElse(modId);
        }

        @Override
        public void render(@NotNull GuiGraphics guiGraphics, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean hovered, float partialTick) {
            if (top + height < y0 || top > y1) return;

            if (hovered && !ModFilterList.this.isDraggingScroll()) {
                guiGraphics.fill(x0 + 1, top, x1 - 5, top + height, 0x22FFFFFF);
            }

            boolean isChecked = selectedMods.contains(modId);
            int color = isChecked ? 0xFFFFD700 : 0xFFAAAAAA;
            String mark = isChecked ? "§a■ " : "§8□ ";

            String countStr = String.valueOf(entryCount);
            int countW = minecraft.font.width(countStr);
            int countX = x1 - 7 - countW;
            int maxNameW = Math.max(16, (countX - 4) - left);

            String full = mark + displayName;
            String trimmed = minecraft.font.plainSubstrByWidth(full, maxNameW);
            int textY = top + (height - 9) / 2;
            guiGraphics.drawString(minecraft.font, trimmed, left, textY, color, false);
            guiGraphics.drawString(minecraft.font, countStr, countX, textY, isChecked ? 0xFFBBBB77 : 0xFF777777, false);
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            if (selectedMods.contains(modId)) {
                selectedMods.remove(modId);
            } else {
                selectedMods.add(modId);
            }
            AbstractConfigPanel.playButtonClickSound();
            if (onFilterChanged != null) onFilterChanged.run();
            return true;
        }
    }
}
