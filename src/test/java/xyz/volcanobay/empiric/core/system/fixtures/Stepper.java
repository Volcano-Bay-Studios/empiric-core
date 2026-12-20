package xyz.volcanobay.empiric.core.system.fixtures;

import xyz.volcanobay.empiric.core.registry.Ref;
import xyz.volcanobay.empiric.core.system.EmpiricSystem;
import xyz.volcanobay.empiric.core.system.Env.Pos;
import xyz.volcanobay.empiric.core.system.Execute;

@EmpiricSystem(group = "fixtures")
public class Stepper {

    public static volatile Ref<Dep> lastDep;

    public Stepper(Ref<Dep> dep) {
        lastDep = dep;
    }

    @Execute
    public void run(Pos pos) {
        pos.x += 1;
    }
}
