package com.dima16263690d.bleckshlng.coremod;

import java.util.Map;

import net.minecraftforge.fml.relauncher.IFMLLoadingPlugin;

/**
 * Loads the native modern liquid renderer and the separate waterlogged-host
 * compatibility hooks. No transformer is installed on BlockStaticLiquid,
 * BlockDynamicLiquid, BlockLiquid or BlockFluidRenderer.
 */
@IFMLLoadingPlugin.MCVersion("1.12.2")
@IFMLLoadingPlugin.TransformerExclusions({
        "com.dima16263690d.bleckshlng.coremod"
})
public final class FluidCorePlugin implements IFMLLoadingPlugin {
    @Override
    public String[] getASMTransformerClass() {
        return new String[] {
                "com.dima16263690d.bleckshlng.coremod.VanillaLiquidTransformer",
                "com.dima16263690d.bleckshlng.coremod.WaterloggedCompatibilityTransformer",
                "com.dima16263690d.bleckshlng.coremod.FluidRenderTransformer"
        };
    }

    @Override
    public String getModContainerClass() {
        return null;
    }

    @Override
    public String getSetupClass() {
        return null;
    }

    @Override
    public void injectData(Map<String, Object> data) {
    }

    @Override
    public String getAccessTransformerClass() {
        return null;
    }
}
