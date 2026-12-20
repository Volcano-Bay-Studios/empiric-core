package xyz.volcanobay.empiric.core;

import xyz.volcanobay.empiric.core.data.SpecRegistry;
import xyz.volcanobay.empiric.core.entry.DataEntrySystem;
import xyz.volcanobay.empiric.core.module.ModuleSystem;
import xyz.volcanobay.empiric.core.plugin.EmpiricPlugin;

import java.util.List;

public final class EmpiricCore {

    private static final EmpiricEngine ENGINE = new EmpiricEngine();

    private EmpiricCore() {
    }

    public static EmpiricEngine engine() {
        return ENGINE;
    }

    public static SpecRegistry specs() {
        return ENGINE.specs();
    }

    public static ModuleSystem modules() {
        return ENGINE.modules();
    }

    public static DataEntrySystem data() {
        return ENGINE.data();
    }

    public static boolean isBootstrapped() {
        return ENGINE.isBootstrapped();
    }

    public static void bootstrap(EmpiricPlugin platform, List<? extends EmpiricPlugin> plugins) {
        ENGINE.bootstrap(platform, plugins);
    }
}
