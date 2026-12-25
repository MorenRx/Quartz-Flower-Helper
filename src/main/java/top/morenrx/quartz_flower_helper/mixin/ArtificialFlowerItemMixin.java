package top.morenrx.quartz_flower_helper.mixin;

import auviotre.enigmatic.addon.contents.items.ArtificialFlower;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.morenrx.quartz_flower_helper.controller.RollAckTracker;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;

@Mixin(ArtificialFlower.class)
public abstract class ArtificialFlowerItemMixin {

    @Unique
    private static final DecimalFormat QFH_PROB_FORMAT = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));

    @Inject(method = "appendHoverText", at = @At("TAIL"))
    private void qfh$appendProbability(ItemStack stack, @Nullable Level worldIn, List<Component> tooltip, TooltipFlag flag, CallbackInfo ci) {
        int rawCount = 0;
        if (stack != null && !stack.isEmpty() && stack.hasTag() && stack.getTag().contains("AllEffectCount")) {
            rawCount = stack.getTag().getInt("AllEffectCount");
        }
        int drawnCount = RollAckTracker.computeDrawnCount(rawCount);
        int divisor = RollAckTracker.computePoolDivisor(rawCount);
        double prob = 100.0 / divisor;
        String probStr = QFH_PROB_FORMAT.format(prob) + "%";

        tooltip.add(Component.translatable("quartz_flower_helper.tooltip.flower_item_prob_label").withStyle(ChatFormatting.GOLD)
                .append(Component.literal(probStr).withStyle(ChatFormatting.YELLOW))
                .append(Component.translatable("quartz_flower_helper.tooltip.flower_item_prob_count", drawnCount).withStyle(ChatFormatting.GRAY)));
    }
}
