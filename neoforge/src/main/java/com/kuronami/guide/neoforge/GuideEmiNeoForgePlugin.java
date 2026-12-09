package com.kuronami.guide.neoforge;

import com.kuronami.guide.client.compat.GuideEmiPlugin;
import dev.emi.emi.api.EmiEntrypoint;

/** EMI's NeoForge annotation scanner finds this subclass; the Fabric entrypoint points at the parent. */
@EmiEntrypoint
public final class GuideEmiNeoForgePlugin extends GuideEmiPlugin {
}
