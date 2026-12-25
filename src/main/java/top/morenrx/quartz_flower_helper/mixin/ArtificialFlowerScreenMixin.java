package top.morenrx.quartz_flower_helper.mixin;

import auviotre.enigmatic.addon.client.screens.ArtificialFlowerScreen;
import auviotre.enigmatic.addon.contents.gui.ArtificialFlowerMenu;
import auviotre.enigmatic.addon.contents.items.ArtificialFlower;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.morenrx.quartz_flower_helper.config.AutoRollConfig;
import top.morenrx.quartz_flower_helper.controller.AutoRollManager;
import top.morenrx.quartz_flower_helper.controller.RollAckTracker;
import top.morenrx.quartz_flower_helper.gui.*;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Mixin(ArtificialFlowerScreen.class)
public abstract class ArtificialFlowerScreenMixin extends AbstractContainerScreen<ArtificialFlowerMenu> implements ArtificialFlowerScreenExtension {

    @Unique
    private static final DecimalFormat QFH_PROB_FORMAT = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));
    @Unique
    private static final DecimalFormat QFH_GRACE_SEC_FORMAT = new DecimalFormat("0.0", DecimalFormatSymbols.getInstance(Locale.ROOT));

    @Unique
    private AttributeConfigPanel qfh$attrPanel;
    @Unique
    private EffectConfigPanel qfh$effectPanel;
    @Unique
    private int qfh$tooltipMouseX;
    @Unique
    private int qfh$tooltipMouseY;

    public ArtificialFlowerScreenMixin(ArtificialFlowerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void onInit(CallbackInfo ci) {
        boolean wasAttrOpen = qfh$attrPanel != null && qfh$attrPanel.isVisible();
        boolean wasEffectOpen = qfh$effectPanel != null && qfh$effectPanel.isVisible();
        String savedSearch = wasAttrOpen ? qfh$attrPanel.getSearchText()
                : (wasEffectOpen ? qfh$effectPanel.getSearchText() : "");
        String savedMinText = wasAttrOpen ? qfh$attrPanel.getMinPercentText() : null;
        String savedMaxText = wasAttrOpen ? qfh$attrPanel.getMaxPercentText() : null;
        int savedEffectTab = qfh$effectPanel != null ? qfh$effectPanel.getActiveEffectTab() : 0;

        ArtificialFlowerScreen self = (ArtificialFlowerScreen) (Object) this;
        qfh$attrPanel = new AttributeConfigPanel(self);
        qfh$effectPanel = new EffectConfigPanel(self);

        qfh$attrPanel.init(this.width, this.height);
        qfh$effectPanel.init(this.width, this.height);

        if (wasAttrOpen) {
            qfh$attrPanel.open();
            qfh$attrPanel.restoreSearchText(savedSearch);
            qfh$attrPanel.restoreRangeText(savedMinText, savedMaxText);
        } else if (wasEffectOpen) {
            qfh$effectPanel.open();
            qfh$effectPanel.restoreActiveEffectTab(savedEffectTab);
            qfh$effectPanel.restoreSearchText(savedSearch);
        }
    }

    @Override
    public AbstractConfigPanel qfh$getActivePanel() {
        if (qfh$attrPanel != null && qfh$attrPanel.isVisible()) {
            return qfh$attrPanel;
        }
        if (qfh$effectPanel != null && qfh$effectPanel.isVisible()) {
            return qfh$effectPanel;
        }
        return null;
    }

    @Override
    public AttributeConfigPanel qfh$getAttrPanel() {
        return qfh$attrPanel;
    }

    @Override
    public EffectConfigPanel qfh$getEffectPanel() {
        return qfh$effectPanel;
    }
    
    @Inject(method = "renderTooltip", at = @At("HEAD"), cancellable = true)
    private void onRenderTooltip(GuiGraphics graphics, int mouseX, int mouseY, CallbackInfo ci) {
        qfh$tooltipMouseX = mouseX;
        qfh$tooltipMouseY = mouseY;
        if (qfh$getActivePanel() != null) {
            ci.cancel();
        }
    }

    @ModifyArg(
            method = "renderTooltip",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;renderComponentTooltip(Lnet/minecraft/client/gui/Font;Ljava/util/List;II)V"
            ),
            index = 1
    )
    private List<Component> qfh$augmentSlotTooltip(List<Component> components) {
        int slotId = qfh$getHoveredFlowerSlot(qfh$tooltipMouseX, qfh$tooltipMouseY);
        if (slotId == -1) {
            return components;
        }
        List<Component> result = new ArrayList<>(components);
        qfh$appendSlotStatusLines(result, slotId);
        return result;
    }

    @Inject(method = "renderTooltip", at = @At("TAIL"))
    private void onRenderTooltipTail(GuiGraphics graphics, int mouseX, int mouseY, CallbackInfo ci) {
        if (qfh$getActivePanel() != null) return;
        int slotId = qfh$getHoveredFlowerSlot(mouseX, mouseY);
        if (slotId >= 0 && slotId < 3) {
            ItemStack flower = ArtificialFlower.Helper.getFlowerStack(this.menu.player, false);
            if (ArtificialFlower.Helper.getAttribute(flower, slotId + 1) == null) {
                List<Component> lines = new ArrayList<>();
                lines.add(Component.translatable("tooltip.enigmaticaddons.artificialFlowerNone").withStyle(ChatFormatting.GRAY));
                qfh$appendSlotStatusLines(lines, slotId);
                graphics.renderComponentTooltip(this.font, lines, mouseX, mouseY + 5);
            }
        }
    }

    @Unique
    private int qfh$getHoveredFlowerSlot(double mouseX, double mouseY) {
        for (int id = 0; id < 3; id++) {
            double dx = mouseX - (this.leftPos + 53);
            double dy = mouseY - (this.topPos + 14 + 20 * id);
            if (dx >= 0.0 && dx < 10.0 && dy >= 0.0 && dy < 10.0) {
                return id;
            }
        }
        for (int id = 4; id < 6; id++) {
            double dx = mouseX - (this.leftPos + 139);
            double dy = mouseY - (this.topPos + 16 + 26 * (id - 4));
            if (dx >= 0.0 && dx < 20.0 && dy >= 0.0 && dy < 20.0) {
                return id;
            }
        }
        return -1;
    }

    @Unique
    private void qfh$appendSlotStatusLines(List<Component> lines, int slotId) {
        boolean isCreative = this.minecraft != null && this.minecraft.player != null && this.minecraft.player.isCreative();
        if (AutoRollManager.INSTANCE.isSlotActive(slotId)) {
            int rolls = AutoRollManager.INSTANCE.getSlotRollCount(slotId);
            if (AutoRollManager.INSTANCE.isSlotInGrace(slotId)) {
                int ticksLeft = AutoRollManager.INSTANCE.getSlotGraceRemainingTicks(slotId);
                String secStr = QFH_GRACE_SEC_FORMAT.format(Math.max(0.0, ticksLeft / 20.0));
                lines.add(Component.translatable("quartz_flower_helper.tooltip.slot_grace", secStr, rolls).withStyle(ChatFormatting.YELLOW));
            } else {
                lines.add(Component.translatable("quartz_flower_helper.tooltip.slot_rolling", rolls).withStyle(ChatFormatting.GREEN));
            }
            lines.add(Component.translatable("quartz_flower_helper.tooltip.slot_hint_stop").withStyle(ChatFormatting.DARK_GRAY));
        } else {
            int selectedCount = AutoRollManager.INSTANCE.getSelectedCountForSlot(slotId, isCreative);
            if (selectedCount > 0) {
                lines.add(Component.translatable("quartz_flower_helper.tooltip.slot_hint_start", selectedCount).withStyle(ChatFormatting.GRAY));
            } else {
                lines.add(Component.translatable("quartz_flower_helper.tooltip.slot_hint_unconfigured").withStyle(ChatFormatting.DARK_GRAY));
            }
            if (isCreative) {
                lines.add(Component.translatable("quartz_flower_helper.tooltip.slot_hint_creative").withStyle(ChatFormatting.AQUA));
            }
        }
    }

    @Unique
    private void qfh$renderActiveSlotOverlay(GuiGraphics graphics, int bx, int by, int size, boolean inGrace) {
        long now = Util.getMillis();
        double pulse = 0.5 + 0.5 * Math.sin(now / (inGrace ? 150.0 : 220.0));
        int fillAlpha = (int) Math.round(inGrace ? (0x36 + pulse * 0x3A) : (0x30 + pulse * 0x36));
        int outlineAlpha = (int) Math.round(0xB0 + pulse * 0x4F);
        int fillRgb = inGrace ? 0xFFD700 : 0x00FF00;
        int outlineRgb = inGrace ? 0xFFCC00 : 0x22FF44;
        graphics.fill(bx, by, bx + size, by + size, (fillAlpha << 24) | fillRgb);
        graphics.renderOutline(bx - 1, by - 1, size + 2, size + 2, (outlineAlpha << 24) | outlineRgb);
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void onRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        AbstractConfigPanel activePanel = qfh$getActivePanel();
        boolean modalOpen = activePanel != null;

        // Active rolling breathing indicators on flower buttons
        for (int id = 0; id < 3; id++) {
            if (AutoRollManager.INSTANCE.isSlotActive(id)) {
                int bx = this.leftPos + 53;
                int by = this.topPos + 14 + 20 * id;
                qfh$renderActiveSlotOverlay(graphics, bx, by, 10, AutoRollManager.INSTANCE.isSlotInGrace(id));
            }
        }

        for (int id = 4; id < 6; id++) {
            if (AutoRollManager.INSTANCE.isSlotActive(id)) {
                int bx = this.leftPos + 139;
                int by = this.topPos + 16 + 26 * (id - 4);
                qfh$renderActiveSlotOverlay(graphics, bx, by, 20, AutoRollManager.INSTANCE.isSlotInGrace(id));
            }
        }

        // Top-right question mark button [?]
        int qx = this.leftPos + this.imageWidth - 14;
        int qy = this.topPos + 3;

        // Calculate positions of config buttons placed next to "属性" and "药水效果"
        int attrTextW = this.font.width(Component.translatable("gui.enigmaticaddons.artificial_flower_attribute"));
        int attrIconX = this.leftPos + 10 + attrTextW + 3;
        int attrIconY = this.topPos + 5;
        boolean hoverAttr = mouseX >= this.leftPos + 8 && mouseX < attrIconX + 11 && mouseY >= this.topPos + 3 && mouseY < this.topPos + 15;
        qfh$renderSliderIcon(graphics, attrIconX, attrIconY, hoverAttr);

        int effectTextW = this.font.width(Component.translatable("gui.enigmaticaddons.artificial_flower_effect"));
        int effectIconX = qfh$getEffectSliderIconX(effectTextW, qx);
        int effectIconY = this.topPos + 5;
        boolean hoverEffect = qfh$isHoveringEffectTrigger(mouseX, mouseY, effectTextW, effectIconX, qx);
        qfh$renderSliderIcon(graphics, effectIconX, effectIconY, hoverEffect);

        // Pool probability info dynamically calculated from flower item
        ItemStack flower = ArtificialFlower.Helper.getFlowerStack(this.menu.player, false);
        int rawCount = 0;
        if (flower != null && !flower.isEmpty() && flower.hasTag() && flower.getTag().contains("AllEffectCount")) {
            rawCount = flower.getTag().getInt("AllEffectCount");
        }
        int drawnCount = RollAckTracker.computeDrawnCount(rawCount);
        int divisor = RollAckTracker.computePoolDivisor(rawCount);
        double prob = 100.0 / divisor;
        String probStr = QFH_PROB_FORMAT.format(prob) + "%";
        String poolText = Component.translatable("quartz_flower_helper.gui.pool_prob_short", probStr).getString();

        int poolX = this.leftPos + 92;
        int poolY = this.topPos + 72;
        int poolTextW = this.font.width(poolText);
        boolean hoverPool = mouseX >= poolX && mouseX <= poolX + poolTextW && mouseY >= poolY - 1 && mouseY <= poolY + 9;
        graphics.drawString(this.font, poolText, poolX, poolY, 0xFF404040, false);

        boolean hoverQ = mouseX >= qx && mouseX < qx + 11 && mouseY >= qy && mouseY < qy + 11;
        graphics.fill(qx, qy, qx + 11, qy + 11, hoverQ ? 0x80555555 : 0x50222222);
        graphics.renderOutline(qx, qy, 11, 11, hoverQ ? 0xFFFFCC00 : 0xFF666666);
        graphics.drawString(this.font, "?", qx + 3, qy + 2, hoverQ ? 0xFFFFCC00 : 0xFFCCCCCC, false);

        // Operation instructions box rendered ABOVE the screen (or scaled/docked on high GUI scales)
        if (AutoRollConfig.getInstance().showHelp) {
            qfh$renderHelpPanel(graphics);
        }

        // Tooltips for flower screen elements (only when modal is NOT open)
        if (!modalOpen) {
            if (hoverAttr) {
                graphics.renderTooltip(this.font, Component.translatable("quartz_flower_helper.tooltip.config_attr"), mouseX, mouseY);
            } else if (hoverEffect) {
                graphics.renderTooltip(this.font, Component.translatable("quartz_flower_helper.tooltip.config_effect"), mouseX, mouseY);
            } else if (hoverQ) {
                graphics.renderTooltip(this.font, Component.translatable("quartz_flower_helper.tooltip.toggle_help"), mouseX, mouseY);
            } else if (hoverPool) {
                List<Component> poolTooltip = new ArrayList<>();
                poolTooltip.add(Component.translatable("quartz_flower_helper.tooltip.pool_prob", probStr).withStyle(ChatFormatting.GOLD));
                poolTooltip.add(Component.translatable("quartz_flower_helper.tooltip.pool_count", drawnCount).withStyle(ChatFormatting.YELLOW));
                poolTooltip.add(Component.translatable("quartz_flower_helper.tooltip.pool_warn1").withStyle(ChatFormatting.RED));
                poolTooltip.add(Component.translatable("quartz_flower_helper.tooltip.pool_warn2").withStyle(ChatFormatting.RED));
                graphics.renderComponentTooltip(this.font, poolTooltip, mouseX, mouseY);
            }
        }

        // Render Centered Modal Dialog strictly at elevated Z-layer (400.0F)
        if (activePanel != null) {
            graphics.flush();
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 400.0F);

            activePanel.render(graphics, mouseX, mouseY, partialTicks);

            graphics.flush();
            graphics.pose().popPose();
        }

        // In-GUI toast notifications rendered below the flower screen
        FlowerNotificationManager.render(graphics, this.font, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, this.width, this.height);
    }

    @Unique
    private int qfh$getEffectSliderIconX(int effectTextW, int qx) {
        int afterTextX = this.leftPos + 100 + effectTextW + 3;
        if (afterTextX + 9 > qx - 2) {
            // Avoid colliding with the top-right [?] button in wide locales (e.g. English "Potion Effect")
            return this.leftPos + 100 - 12;
        }
        return afterTextX;
    }

    @Unique
    private boolean qfh$isHoveringEffectTrigger(double mouseX, double mouseY, int effectTextW, int effectIconX, int qx) {
        if (mouseY < this.topPos + 3 || mouseY >= this.topPos + 15) return false;
        int minX = Math.min(this.leftPos + 98, effectIconX - 1);
        int maxX = Math.min(qx - 1, Math.max(this.leftPos + 100 + effectTextW + 2, effectIconX + 11));
        return mouseX >= minX && mouseX < maxX;
    }

    @Unique
    private void qfh$renderHelpPanel(GuiGraphics graphics) {
        boolean isCreative = this.minecraft != null && this.minecraft.player != null && this.minecraft.player.isCreative();
        List<String> lines = new ArrayList<>();
        lines.add(Component.translatable("quartz_flower_helper.help.title").getString());
        lines.add(Component.translatable("quartz_flower_helper.help.line1").getString());
        lines.add(Component.translatable("quartz_flower_helper.help.line2").getString());
        lines.add(Component.translatable("quartz_flower_helper.help.line3").getString());
        if (isCreative) {
            lines.add(Component.translatable("quartz_flower_helper.help.creative_tip").getString());
        }
        lines.add(Component.translatable("quartz_flower_helper.help.hide_tip").getString());

        int maxTextW = 0;
        for (String line : lines) {
            maxTextW = Math.max(maxTextW, this.font.width(line));
        }

        final int baseH = lines.size() * 10 + 4;
        final int baseW = Math.max(this.imageWidth, maxTextW + 10);
        float scale;
        int hx;
        int hy;

        if (this.topPos >= baseH + 4) {
            scale = 1.0F;
            int scaledW = baseW;
            if (scaledW > this.width - 4) {
                scale = (this.width - 4) / (float) baseW;
                scaledW = Math.round(baseW * scale);
            }
            hx = Math.max(2, Math.min(this.width - scaledW - 2, this.leftPos + (this.imageWidth - scaledW) / 2));
            hy = this.topPos - Math.round(baseH * scale) - 2;
        } else if (this.topPos >= 40) {
            scale = (this.topPos - 4) / (float) baseH;
            int scaledW = Math.round(baseW * scale);
            hx = Math.max(2, Math.min(this.width - scaledW - 2, this.leftPos + (this.imageWidth - scaledW) / 2));
            hy = 2;
        } else if (this.leftPos >= 140) {
            scale = Math.min(0.75F, (this.leftPos - 6) / (float) baseW);
            int scaledW = Math.round(baseW * scale);
            hx = Math.max(2, this.leftPos - scaledW - 4);
            hy = Math.max(2, this.topPos);
        } else {
            scale = Math.max(0.45F, (this.topPos - 4) / (float) baseH);
            int scaledW = Math.round(baseW * scale);
            hx = Math.max(2, Math.min(this.width - scaledW - 2, this.leftPos + (this.imageWidth - scaledW) / 2));
            hy = 2;
        }

        graphics.pose().pushPose();
        graphics.pose().translate(hx, hy, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);

        graphics.fill(0, 0, baseW, baseH, 0xD8101010);
        graphics.renderOutline(0, 0, baseW, baseH, 0xFF444444);

        for (int i = 0; i < lines.size(); i++) {
            int color = (i == 0) ? 0xFFFFCC00 : (i == lines.size() - 1 ? 0xFFAAAAAA : 0xFFFFFFFF);
            graphics.drawString(this.font, lines.get(i), 5, 3 + i * 10, color, false);
        }

        graphics.pose().popPose();
    }

    @Unique
    private void qfh$renderSliderIcon(GuiGraphics graphics, int bx, int by, boolean hovered) {
        int lineColor = hovered ? 0xFFFFCC00 : 0xFF777777;
        int knobColor = hovered ? 0xFFFFFFFF : 0xFFAAAAAA;

        // Custom pixel-art slider preferences icon (9x8)
        // Bar 1: line from bx to bx+8, knob at bx+2
        graphics.fill(bx, by + 1, bx + 9, by + 2, lineColor);
        graphics.fill(bx + 2, by, bx + 4, by + 3, knobColor);

        // Bar 2: line from bx to bx+8, knob at bx+6
        graphics.fill(bx, by + 4, bx + 9, by + 5, lineColor);
        graphics.fill(bx + 6, by + 3, bx + 8, by + 6, knobColor);

        // Bar 3: line from bx to bx+8, knob at bx+3
        graphics.fill(bx, by + 7, bx + 9, by + 8, lineColor);
        graphics.fill(bx + 3, by + 6, bx + 5, by + 9, knobColor);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        ArtificialFlowerScreen self = (ArtificialFlowerScreen) (Object) this;
        AutoRollManager.INSTANCE.onScreenTick(self);
    }

    @Override
    public void removed() {
        super.removed();
        if (qfh$attrPanel != null) qfh$attrPanel.close();
        if (qfh$effectPanel != null) qfh$effectPanel.close();
        AutoRollManager.INSTANCE.onScreenClose();
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void onMouseClicked(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        AbstractConfigPanel activePanel = qfh$getActivePanel();
        if (activePanel != null) {
            activePanel.mouseClicked(mouseX, mouseY, button);
            cir.setReturnValue(true);
            return;
        }

        // Check top-right [?] button
        int qx = this.leftPos + this.imageWidth - 14;
        int qy = this.topPos + 3;
        if (button == 0 && mouseX >= qx && mouseX < qx + 11 && mouseY >= qy && mouseY < qy + 11) {
            AutoRollConfig.getInstance().showHelp = !AutoRollConfig.getInstance().showHelp;
            AutoRollConfig.requestSave();
            AbstractConfigPanel.playButtonClickSound();
            cir.setReturnValue(true);
            return;
        }

        // Check "属性" area and its slider icon
        int attrTextW = this.font.width(Component.translatable("gui.enigmaticaddons.artificial_flower_attribute"));
        int attrIconX = this.leftPos + 10 + attrTextW + 3;
        if (button == 0 && mouseX >= this.leftPos + 8 && mouseX < attrIconX + 11 && mouseY >= this.topPos + 3 && mouseY < this.topPos + 15) {
            if (qfh$effectPanel != null) qfh$effectPanel.close();
            if (qfh$attrPanel != null) {
                qfh$attrPanel.open();
                AbstractConfigPanel.playButtonClickSound();
                cir.setReturnValue(true);
                return;
            }
        }

        // Check "药水效果" area and its slider icon
        int effectTextW = this.font.width(Component.translatable("gui.enigmaticaddons.artificial_flower_effect"));
        int effectIconX = qfh$getEffectSliderIconX(effectTextW, qx);
        if (button == 0 && qfh$isHoveringEffectTrigger(mouseX, mouseY, effectTextW, effectIconX, qx)) {
            if (qfh$attrPanel != null) qfh$attrPanel.close();
            if (qfh$effectPanel != null) {
                qfh$effectPanel.open();
                AbstractConfigPanel.playButtonClickSound();
                cir.setReturnValue(true);
                return;
            }
        }

        // Right-click directly on flower buttons (button == 1) to toggle auto-roll
        // Creative Ctrl+Right-Click directly applies a random selected attribute/effect via creative NBT slot packet
        if (button == 1) {
            int slotId = qfh$getHoveredFlowerSlot(mouseX, mouseY);
            if (slotId != -1) {
                AbstractConfigPanel.playButtonClickSound();
                boolean creativeDirect = Screen.hasControlDown()
                        && this.minecraft != null
                        && this.minecraft.player != null
                        && this.minecraft.player.isCreative();
                if (creativeDirect) {
                    AutoRollManager.INSTANCE.creativeDirectRollSlot(slotId);
                } else {
                    AutoRollManager.INSTANCE.toggleSlot(slotId);
                }
                cir.setReturnValue(true);
                return;
            }
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        AbstractConfigPanel activePanel = qfh$getActivePanel();
        if (activePanel != null) {
            return activePanel.mouseScrolled(mouseX, mouseY, delta);
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        AbstractConfigPanel activePanel = qfh$getActivePanel();
        if (activePanel != null) {
            return activePanel.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        AbstractConfigPanel activePanel = qfh$getActivePanel();
        if (activePanel != null) {
            return activePanel.mouseReleased(mouseX, mouseY, button);
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        AbstractConfigPanel activePanel = qfh$getActivePanel();
        if (activePanel != null) {
            if (activePanel.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
            if (!activePanel.isAnyBoxFocused() && this.minecraft != null && this.minecraft.options.keyInventory.matches(keyCode, scanCode)) {
                activePanel.close();
                return true;
            }
            return false;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        AbstractConfigPanel activePanel = qfh$getActivePanel();
        if (activePanel != null) {
            return activePanel.charTyped(codePoint, modifiers);
        }
        return super.charTyped(codePoint, modifiers);
    }
}
