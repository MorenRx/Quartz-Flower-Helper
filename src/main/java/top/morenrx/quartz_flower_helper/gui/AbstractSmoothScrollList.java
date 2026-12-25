package top.morenrx.quartz_flower_helper.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Shared base list implementing frame-rate independent exponential decay inertia scrolling,
 * 4px Euclidean drag separation, EMA flick physics, and a slim 4px draggable scrollbar.
 */
public abstract class AbstractSmoothScrollList<E extends AbstractSmoothScrollList.BaseEntry<E>> extends AbstractSelectionList<E> {
    public abstract static class BaseEntry<T extends BaseEntry<T>> extends AbstractSelectionList.Entry<T> {
    }
    protected static final double DRAG_THRESHOLD = 4.0;
    protected static final double FRICTION = 8.5;

    protected boolean isDraggingScrollbar = false;
    protected E hoveredEntry = null;

    protected double mouseDownX = 0;
    protected double mouseDownY = 0;
    protected double initialScrollAmount = 0;
    protected boolean isDraggingContent = false;
    protected boolean hasDragged = false;
    protected E pressedEntry = null;

    protected double scrollVelocity = 0.0;
    protected long lastFrameTime = 0L;
    protected double lastDragY = 0;
    protected long lastDragTime = 0L;
    protected double dragVelocity = 0.0;

    protected AbstractSmoothScrollList(Minecraft mc, int width, int height, int top, int bottom, int itemHeight) {
        super(mc, width, height, top, bottom, itemHeight);
    }

    public void resetInertia() {
        this.scrollVelocity = 0.0;
        this.isDraggingContent = false;
        this.isDraggingScrollbar = false;
        this.hasDragged = false;
        this.pressedEntry = null;
        this.initialScrollAmount = 0.0;
        this.lastDragY = 0.0;
        this.lastDragTime = 0L;
        this.dragVelocity = 0.0;
        this.lastFrameTime = 0L;
    }

    public boolean isDraggingScroll() {
        return this.hasDragged;
    }

    protected int getEntryHeight(E entry) {
        return this.itemHeight;
    }

    protected int getBackgroundColor() {
        return 0x90111111;
    }

    protected int getBorderColor() {
        return 0xFF444444;
    }

    protected int getScrollbarTrackColor() {
        return 0xFF1A1A1A;
    }

    protected boolean supportsRightClick() {
        return false;
    }

    protected void renderOverlayInsideScissor(@NotNull GuiGraphics guiGraphics) {
    }

    @Override
    public int getMaxPosition() {
        int total = 2;
        for (E e : this.children()) {
            total += getEntryHeight(e);
        }
        return total;
    }

    @Override
    public int getRowTop(int index) {
        int top = this.y0 + 1 - (int) this.getScrollAmount();
        for (int i = 0; i < index && i < this.children().size(); i++) {
            top += getEntryHeight(this.children().get(i));
        }
        return top;
    }

    @Override
    public int getRowBottom(int index) {
        if (index >= 0 && index < this.children().size()) {
            return this.getRowTop(index) + getEntryHeight(this.children().get(index));
        }
        return this.getRowTop(index) + this.itemHeight;
    }

    @Override
    protected void renderList(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int count = this.getItemCount();
        int top = this.y0 + 1 - (int) this.getScrollAmount();
        int rowLeft = this.getRowLeft();
        int rowWidth = this.getRowWidth();
        E hoveredRow = (!hasDragged && Math.abs(this.scrollVelocity) < 60.0 && this.isMouseOver(mouseX, mouseY))
                ? this.findEntryAtPosition(mouseX, mouseY)
                : null;

        for (int i = 0; i < count; ++i) {
            E entry = this.children().get(i);
            int entryHeight = getEntryHeight(entry);
            int bottom = top + entryHeight;
            if (bottom >= this.y0 && top <= this.y1) {
                entry.render(graphics, i, top, rowLeft, rowWidth, entryHeight, mouseX, mouseY,
                        hoveredRow == entry, partialTick);
            }
            top += entryHeight;
        }
    }

    @Nullable
    public E findEntryAtPosition(double mouseX, double mouseY) {
        if (mouseX < this.x0 || mouseX > this.x1 || mouseY < this.y0 || mouseY > this.y1) {
            return null;
        }

        int top = this.y0 + 1 - (int) this.getScrollAmount();
        for (E entry : this.children()) {
            int bottom = top + getEntryHeight(entry);
            if (mouseY >= top && mouseY < bottom) {
                return entry;
            }
            top = bottom;
        }
        return null;
    }

    @Override
    public void render(@NotNull GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        hoveredEntry = null;

        long now = System.currentTimeMillis();
        if (this.lastFrameTime == 0L) {
            this.lastFrameTime = now;
        }
        double dt = (now - this.lastFrameTime) / 1000.0;
        this.lastFrameTime = now;
        if (dt > 0.1) dt = 0.1;

        if (!this.isDraggingContent && Math.abs(this.scrollVelocity) > 1.0) {
            int maxScroll = this.getMaxScroll();
            if (maxScroll > 0) {
                double decay = Math.exp(-FRICTION * dt);
                double displacement = this.scrollVelocity * (1.0 - decay) / FRICTION;
                double newScroll = this.getScrollAmount() - displacement;

                if (newScroll <= 0) {
                    this.setScrollAmount(0);
                    this.scrollVelocity = 0.0;
                } else if (newScroll >= maxScroll) {
                    this.setScrollAmount(maxScroll);
                    this.scrollVelocity = 0.0;
                } else {
                    this.setScrollAmount(newScroll);
                    this.scrollVelocity *= decay;
                }
            } else {
                this.setScrollAmount(0);
                this.scrollVelocity = 0.0;
            }
        } else if (!this.isDraggingContent) {
            this.scrollVelocity = 0.0;
        }

        guiGraphics.fill(this.x0, this.y0, this.x1, this.y1, getBackgroundColor());
        guiGraphics.renderOutline(this.x0, this.y0, this.x1 - this.x0, this.y1 - this.y0, getBorderColor());

        guiGraphics.enableScissor(this.x0 + 1, this.y0 + 1, this.x1 - 1, this.y1 - 1);
        this.renderList(guiGraphics, mouseX, mouseY, partialTick);
        this.renderOverlayInsideScissor(guiGraphics);
        guiGraphics.disableScissor();

        if (!hasDragged && Math.abs(this.scrollVelocity) < 60.0
                && mouseX >= this.x0 && mouseX <= this.x1 && mouseY >= this.y0 && mouseY <= this.y1) {
            hoveredEntry = this.findEntryAtPosition(mouseX, mouseY);
        }

        int maxScroll = this.getMaxScroll();
        if (maxScroll > 0) {
            int scrollbarPosition = this.getScrollbarPosition();
            int listH = this.y1 - this.y0;
            int scrollbarHeight = (int) ((float) (listH * listH) / (float) this.getMaxPosition());
            scrollbarHeight = Math.max(16, Math.min(scrollbarHeight, listH - 4));
            int scrollbarY = Math.round((float) (this.getScrollAmount() * (listH - scrollbarHeight) / (double) maxScroll)) + this.y0;

            guiGraphics.fill(scrollbarPosition, this.y0, scrollbarPosition + 4, this.y1, getScrollbarTrackColor());
            int barColor = isDraggingScrollbar ? 0xFFAAAAAA : 0xFF777777;
            guiGraphics.fill(scrollbarPosition, scrollbarY, scrollbarPosition + 4, scrollbarY + scrollbarHeight, barColor);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && this.getMaxScroll() > 0 && mouseX >= getScrollbarPosition() && mouseX <= getScrollbarPosition() + 6 && mouseY >= this.y0 && mouseY <= this.y1) {
            this.scrollVelocity = 0.0;
            this.isDraggingScrollbar = true;
            return true;
        }
        if (!this.isMouseOver(mouseX, mouseY)) {
            return false;
        }

        if (button == 1 && supportsRightClick()) {
            this.scrollVelocity = 0.0;
            E entry = this.findEntryAtPosition(mouseX, mouseY);
            if (entry != null) {
                return entry.mouseClicked(mouseX, mouseY, 1);
            }
            return false;
        }

        if (button == 0) {
            this.scrollVelocity = 0.0;
            this.mouseDownX = mouseX;
            this.mouseDownY = mouseY;
            this.lastDragY = mouseY;
            this.lastDragTime = System.currentTimeMillis();
            this.dragVelocity = 0.0;
            this.initialScrollAmount = this.getScrollAmount();
            this.isDraggingContent = true;
            this.hasDragged = false;
            this.pressedEntry = this.findEntryAtPosition(mouseX, mouseY);
            return true;
        }

        return false;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0) {
            boolean wasDraggingScrollbar = this.isDraggingScrollbar;
            this.isDraggingScrollbar = false;
            if (this.isDraggingContent) {
                this.isDraggingContent = false;
                boolean dragged = this.hasDragged;
                this.hasDragged = false;
                E entry = this.pressedEntry;
                this.pressedEntry = null;

                if (!dragged && entry != null) {
                    entry.mouseClicked(mouseX, mouseY, 0);
                } else if (dragged) {
                    long now = System.currentTimeMillis();
                    if (now - this.lastDragTime <= 100) {
                        this.scrollVelocity = Math.max(-3000.0, Math.min(3000.0, this.dragVelocity));
                    } else {
                        this.scrollVelocity = 0.0;
                    }
                    this.lastFrameTime = now;
                }
                return true;
            }
            if (wasDraggingScrollbar) {
                return true;
            }
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && this.isDraggingScrollbar) {
            this.scrollVelocity = 0.0;
            int maxScroll = this.getMaxScroll();
            if (maxScroll > 0) {
                int listH = this.y1 - this.y0;
                int scrollbarHeight = (int) ((float) (listH * listH) / (float) this.getMaxPosition());
                scrollbarHeight = Math.max(16, Math.min(scrollbarHeight, listH - 4));
                double scrollFactor = (double) maxScroll / (double) Math.max(1, listH - scrollbarHeight);
                this.setScrollAmount(this.getScrollAmount() + dragY * scrollFactor);
            }
            return true;
        }

        if (button == 0 && this.isDraggingContent) {
            double deltaY = mouseY - this.mouseDownY;
            double distance = Math.hypot(mouseX - this.mouseDownX, deltaY);
            if (distance >= DRAG_THRESHOLD) {
                this.hasDragged = true;
            }
            if (this.hasDragged) {
                this.setScrollAmount(this.initialScrollAmount - deltaY);
                long now = System.currentTimeMillis();
                long dtMs = now - this.lastDragTime;
                if (dtMs > 5) {
                    double instV = (mouseY - this.lastDragY) / (dtMs / 1000.0);
                    this.dragVelocity = this.dragVelocity * 0.4 + instV * 0.6;
                    this.lastDragY = mouseY;
                    this.lastDragTime = now;
                }
            }
            return true;
        }

        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (!this.isMouseOver(mouseX, mouseY)) {
            return false;
        }
        this.scrollVelocity += delta * 350.0;
        this.scrollVelocity = Math.max(-3000.0, Math.min(3000.0, this.scrollVelocity));
        return true;
    }

    @Override
    protected int getScrollbarPosition() {
        return this.getRight() - 5;
    }

    @Override
    public int getRowWidth() {
        return this.width - 10;
    }

    @Override
    protected void renderSelection(@NotNull GuiGraphics guiGraphics, int top, int width, int height, int outerColor, int innerColor) {
    }

    @Override
    protected boolean isSelectedItem(int index) {
        return false;
    }

    @Override
    public void updateNarration(@NotNull NarrationElementOutput output) {
    }
}
