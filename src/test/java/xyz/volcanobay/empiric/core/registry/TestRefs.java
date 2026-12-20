package xyz.volcanobay.empiric.core.registry;

import xyz.volcanobay.empiric.core.registry.fixtures.annotated.Annotated;
import xyz.volcanobay.empiric.core.registry.fixtures.classmodules.ok.ThingModule;
import xyz.volcanobay.empiric.core.registry.fixtures.createreg.WizardRegistry;
import xyz.volcanobay.empiric.core.registry.fixtures.declared.Ordered;
import xyz.volcanobay.empiric.core.registry.fixtures.factory.Holder;
import xyz.volcanobay.empiric.core.registry.fixtures.rankslazy.Two;
import xyz.volcanobay.empiric.core.registry.fixtures.reffill.Solo;
import xyz.volcanobay.empiric.core.registry.fixtures.variants.Colored;

final class TestRefs {

    private TestRefs() {
    }

    static void reset() {
        Colored.RED.unbind();
        Colored.BLUE.unbind();
        WizardRegistry.WIZARDS.unbind();
        Solo.SELF.unbind();
        Solo.AS_THING.unbind();
        Two.SELF.unbind();
        Holder.A.unbind();
        Holder.B.unbind();
        Holder.C.unbind();
        Ordered.ZETA.unbind();
        Ordered.ALPHA.unbind();
        Ordered.MID.unbind();
        ThingModule.TYPE.unbind();
        Annotated.Pulse.KEY.unbind();
        Annotated.TOCK.unbind();
        Annotated.PALETTE.unbind();
    }
}
