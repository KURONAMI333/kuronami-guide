package com.kuronami.guide.neoforge;

import com.kuronami.guide.client.compat.GuideReiPlugin;
import me.shedaniel.rei.forge.REIPluginClient;

/** REI's NeoForge annotation scanner finds this subclass; the Fabric entrypoint points at the parent. */
@REIPluginClient
public final class GuideReiNeoForgePlugin extends GuideReiPlugin {
}
