package top.morenrx.quartz_flower_helper;

import net.minecraftforge.fml.IExtensionPoint;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import top.morenrx.quartz_flower_helper.config.AutoRollConfig;

@Mod(QuartzFlowerHelper.MODID)
public class QuartzFlowerHelper {
    public static final String MODID = "quartz_flower_helper";

    public QuartzFlowerHelper(FMLJavaModLoadingContext context) {
        context.registerExtensionPoint(
                IExtensionPoint.DisplayTest.class,
                () -> new IExtensionPoint.DisplayTest(() -> IExtensionPoint.DisplayTest.IGNORESERVERONLY, (a, b) -> true)
        );
        if (FMLEnvironment.dist.isClient()) {
            ClientInit.init();
        }
    }

    private static class ClientInit {
        private static void init() {
            AutoRollConfig.load();
        }
    }
}
