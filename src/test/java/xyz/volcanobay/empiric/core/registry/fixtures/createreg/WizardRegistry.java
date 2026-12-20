package xyz.volcanobay.empiric.core.registry.fixtures.createreg;

import xyz.volcanobay.empiric.core.registry.CreateRegistry;
import xyz.volcanobay.empiric.core.registry.Ref;
import xyz.volcanobay.empiric.core.registry.SimpleRegistry;
import xyz.volcanobay.empiric.core.registry.support.Wizard;

public class WizardRegistry {

    @CreateRegistry("test:wizards")
    public static final Ref<SimpleRegistry<Wizard>> WIZARDS = Ref.create();
}
