package com.kuronami.guide.forge;

import com.kuronami.guide.client.compat.GuideEmiPlugin;
import dev.emi.emi.api.EmiEntrypoint;

/** EMI's Forge annotation scanner finds this subclass; the Fabric entrypoint points at the parent. */
@EmiEntrypoint
public final class GuideEmiForgePlugin extends GuideEmiPlugin {
}
