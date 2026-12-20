package xyz.volcanobay.empiric.core.registry.support;

import xyz.volcanobay.empiric.core.registry.ClassScanner;
import xyz.volcanobay.empiric.core.registry.RegistrationAdapter;
import xyz.volcanobay.empiric.core.registry.RegistrySystem;
import xyz.volcanobay.empiric.core.registry.ScanResult;

import java.nio.file.Path;

public final class Scans {

    private Scans() {
    }

    public static ScanResult scan(Class<?> anchor, String namespace) throws Exception {
        ClassScanner scanner = new ClassScanner();
        Path root = Path.of(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
        scanner.scan(root, anchor.getPackageName(), namespace);
        return scanner.result();
    }

    public static RegistrySystem system(Class<?> anchor, String namespace, RegistrationAdapter<?>... adapters) throws Exception {
        RegistrySystem system = new RegistrySystem();
        for (RegistrationAdapter<?> adapter : adapters) {
            system.bindAdapter(adapter);
        }
        system.addScan(scan(anchor, namespace));
        return system;
    }
}
