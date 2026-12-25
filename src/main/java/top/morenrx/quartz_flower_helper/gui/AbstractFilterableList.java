package top.morenrx.quartz_flower_helper.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import top.morenrx.quartz_flower_helper.compat.JecHelper;
import top.morenrx.quartz_flower_helper.compat.ModCompat;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public abstract class AbstractFilterableList extends AbstractSmoothScrollList<AbstractFilterableList.Entry> {
    protected String currentFilter = "";
    protected final Set<String> modFilter = new HashSet<>();

    public AbstractFilterableList(Minecraft mc, int width, int height, int top, int bottom, int itemHeight) {
        super(mc, width, height, top, bottom, itemHeight);
    }

    public static boolean containsMatch(String target, String query) {
        if (target == null || query == null) return false;
        if (query.isEmpty()) return true;

        if (target.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))) {
            return true;
        }

        if (ModCompat.isJecharactersLoaded()) {
            return JecHelper.contains(target, query);
        }

        return false;
    }

    public void setFilter(String query) {
        resetInertia();
        setScrollAmount(0.0);
        this.currentFilter = query == null ? "" : query.trim();
        rebuildEntries();
    }

    public void setModFilter(Set<String> selectedMods) {
        resetInertia();
        setScrollAmount(0.0);
        this.modFilter.clear();
        if (selectedMods != null) {
            this.modFilter.addAll(selectedMods);
        }
        rebuildEntries();
    }

    public abstract void rebuildEntries();

    public abstract void clearSelection();

    @Override
    protected int getEntryHeight(Entry entry) {
        return entry.getHeight();
    }

    @Override
    protected boolean supportsRightClick() {
        return true;
    }

    protected boolean hasPinnedSection() {
        return !this.children().isEmpty()
                && this.children().get(0) instanceof SeparatorEntry sep
                && sep.pinnedHeader;
    }

    @Nullable
    public SeparatorEntry getCurrentStickySeparator() {
        if (this.getMaxScroll() <= 0) return null;
        SeparatorEntry currentStickySep = null;
        int currentY = this.y0 + 1 - (int) this.getScrollAmount();

        for (int i = 0; i < this.children().size(); i++) {
            Entry e = this.children().get(i);
            if (e instanceof SeparatorEntry sep) {
                if (currentY <= this.y0 + 1) {
                    currentStickySep = sep;
                } else {
                    break;
                }
            }
            currentY += e.getHeight();
        }
        return currentStickySep;
    }

    @Nullable
    @Override
    public Entry findEntryAtPosition(double mouseX, double mouseY) {
        if (mouseX < this.x0 || mouseX > this.x1 || mouseY < this.y0 || mouseY > this.y1) {
            return null;
        }

        SeparatorEntry stickySep = getCurrentStickySeparator();
        if (stickySep != null && mouseY >= this.y0 + 1 && mouseY < this.y0 + 1 + 16) {
            return stickySep;
        }

        return super.findEntryAtPosition(mouseX, mouseY);
    }

    @Override
    protected void renderOverlayInsideScissor(@NotNull GuiGraphics guiGraphics) {
        if (this.children().isEmpty()) {
            Component emptyMsg = Component.translatable("quartz_flower_helper.list.empty");
            int textW = minecraft.font.width(emptyMsg);
            int textX = this.x0 + (this.x1 - this.x0 - textW) / 2;
            int textY = this.y0 + (this.y1 - this.y0 - 9) / 2;
            guiGraphics.drawString(minecraft.font, emptyMsg, textX, textY, 0xFF777777, false);
            return;
        }
        SeparatorEntry stickySep = getCurrentStickySeparator();
        if (stickySep != null) {
            int stickyH = 16;
            guiGraphics.fill(this.x0 + 1, this.y0 + 1, this.x1 - 1, this.y0 + 1 + stickyH, 0xFF24252A);
            guiGraphics.drawString(minecraft.font, stickySep.title, this.x0 + 6, this.y0 + 5, 0xFFFFCC00, false);
        }
    }

    public void renderHoverTooltip(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        if (hoveredEntry instanceof AbstractItemEntry item) {
            renderItemTooltip(guiGraphics, item, mouseX, mouseY);
        }
    }

    protected abstract void renderItemTooltip(GuiGraphics guiGraphics, AbstractItemEntry item, int mouseX, int mouseY);

    public abstract static class Entry extends AbstractSmoothScrollList.BaseEntry<Entry> {
        public abstract int getHeight();
    }

    public class SeparatorEntry extends Entry {
        public final Component title;
        public final boolean pinnedHeader;

        public SeparatorEntry(Component title) {
            this(title, false);
        }

        public SeparatorEntry(Component title, boolean pinnedHeader) {
            this.title = title;
            this.pinnedHeader = pinnedHeader;
        }

        @Override
        public int getHeight() {
            return 16;
        }

        @Override
        public void render(@NotNull GuiGraphics guiGraphics, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean hovered, float partialTick) {
            if (top + height < y0 || top > y1) return;
            guiGraphics.fill(x0 + 1, top, x1 - 1, top + 16, 0xFF24252A);
            guiGraphics.drawString(minecraft.font, title, x0 + 6, top + 4, 0xFFFFCC00, false);
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            if (button == 0) {
                int targetScroll = 0;
                for (Entry e : AbstractFilterableList.this.children()) {
                    if (e == this) break;
                    targetScroll += e.getHeight();
                }
                AbstractFilterableList.this.setScrollAmount(targetScroll);
                AbstractConfigPanel.playButtonClickSound();
                return true;
            }
            return false;
        }
    }

    public abstract class AbstractItemEntry extends Entry {
        @Override
        public int getHeight() {
            return 14;
        }

        public abstract Component getDisplayName();
        public abstract boolean isSelected();
        public abstract boolean isFavorite();
        public abstract int getTextColor();
        public abstract void onToggleFavorite();
        public abstract void onToggleSelection();

        public boolean isSelectionBlocked() {
            return false;
        }

        @Override
        public void render(@NotNull GuiGraphics guiGraphics, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean hovered, float partialTick) {
            if (top + height < y0 || top > y1) return;

            boolean blocked = isSelectionBlocked();
            if (hovered && !AbstractFilterableList.this.isDraggingScroll()) {
                guiGraphics.fill(x0 + 1, top, x1 - 5, top + height, blocked ? 0x16FFFFFF : 0x22FFFFFF);
            }

            boolean selected = !blocked && isSelected();
            boolean favorite = !blocked && isFavorite();
            int color = getTextColor();

            if (blocked) {
                renderProhibitionIcon(guiGraphics, left + 3, top + (height - 7) / 2, 0xFFE05252);
                guiGraphics.pose().pushPose();
                guiGraphics.pose().translate(left + 12, top + (height - 9 * 0.85f) / 2.0f, 0);
                guiGraphics.pose().scale(0.85f, 0.85f, 1.0f);
                guiGraphics.drawString(minecraft.font, getDisplayName(), 0, 0, color, false);
                guiGraphics.pose().popPose();
            } else {
                String checkMark = selected ? "§a■ " : "§8□ ";
                String favMark = favorite ? "§6★ " : "";
                Component text = Component.literal(favMark + checkMark).append(getDisplayName());
                guiGraphics.pose().pushPose();
                guiGraphics.pose().translate(left + 3, top + (height - 9 * 0.85f) / 2.0f, 0);
                guiGraphics.pose().scale(0.85f, 0.85f, 1.0f);
                guiGraphics.drawString(minecraft.font, text, 0, 0, color, false);
                guiGraphics.pose().popPose();
            }
        }

        private void renderProhibitionIcon(GuiGraphics guiGraphics, int ix, int iy, int iconColor) {
            // Crisp 7x7 pixel-art prohibition sign (circle + diagonal slash)
            guiGraphics.fill(ix + 2, iy, ix + 5, iy + 1, iconColor);
            guiGraphics.fill(ix + 2, iy + 6, ix + 5, iy + 7, iconColor);
            guiGraphics.fill(ix, iy + 2, ix + 1, iy + 5, iconColor);
            guiGraphics.fill(ix + 6, iy + 2, ix + 7, iy + 5, iconColor);
            guiGraphics.fill(ix + 1, iy + 1, ix + 2, iy + 2, iconColor);
            guiGraphics.fill(ix + 5, iy + 1, ix + 6, iy + 2, iconColor);
            guiGraphics.fill(ix + 1, iy + 5, ix + 2, iy + 6, iconColor);
            guiGraphics.fill(ix + 5, iy + 5, ix + 6, iy + 6, iconColor);
            guiGraphics.fill(ix + 2, iy + 2, ix + 3, iy + 3, iconColor);
            guiGraphics.fill(ix + 3, iy + 3, ix + 4, iy + 4, iconColor);
            guiGraphics.fill(ix + 4, iy + 4, ix + 5, iy + 5, iconColor);
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            if (isSelectionBlocked()) {
                return true;
            }

            if (button == 1) { // Right-click: Toggle Favorite (immediately re-sorts without jumping to top)
                boolean hadPinned = AbstractFilterableList.this.hasPinnedSection();
                double prevScroll = AbstractFilterableList.this.getScrollAmount();
                onToggleFavorite();
                rebuildEntries();
                boolean hasPinned = AbstractFilterableList.this.hasPinnedSection();
                double adjustedScroll = prevScroll;
                if (prevScroll > 0.0) {
                    if (!hadPinned && hasPinned) {
                        adjustedScroll += 16.0;
                    } else if (hadPinned && !hasPinned) {
                        adjustedScroll = Math.max(0.0, adjustedScroll - 16.0);
                    }
                }
                AbstractFilterableList.this.setScrollAmount(
                        Math.max(0.0, Math.min(adjustedScroll, AbstractFilterableList.this.getMaxScroll())));
                AbstractConfigPanel.playButtonClickSound();
                return true;
            }

            if (button == 0) { // Left-click: Toggle Selection (does NOT re-sort immediately)
                onToggleSelection();
                AbstractConfigPanel.playButtonClickSound();
                return true;
            }

            return false;
        }
    }
}
