package xyz.volcanobay.empiric.core.sound.node;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundNode;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;

import java.util.List;

final class EnvelopeNodes {

    private EnvelopeNodes() {
    }

    static void register(SoundNodeRegistry registry) {
        registry.register(SoundNodeType.of("empiric:adsr", (params, random) -> new AdsrNode(params)).gate("gate").param("attack", 0.005).param("decay", 0.1).param("sustain", 0.7).param("release", 0.2));
        registry.register(SoundNodeType.of("empiric:envelope", (params, random) -> new SegmentEnvelopeNode(params)).gate("gate").param("start", 0).param("points"));
    }

    private abstract static class EnvelopeNode extends SoundNode {

        protected int idle;

        protected void countIdle(boolean isIdle) {
            if (!isIdle) {
                idle = 0;
            } else if (idle < Integer.MAX_VALUE) {
                idle++;
            }
        }

        @Override
        public int idleSamples() {
            return idle;
        }
    }

    private static final class AdsrNode extends EnvelopeNode {

        private enum Stage {
            IDLE,
            ATTACK,
            DECAY,
            SUSTAIN,
            RELEASE
        }

        private final float attackStep;
        private final float decayStep;
        private final float sustain;
        private final int releaseSamples;
        private Stage stage = Stage.IDLE;
        private boolean gateHigh;
        private float level;
        private float releaseStep;

        private AdsrNode(DataObject params) {
            sustain = (float) Math.max(0, Math.min(1, params.getDouble("sustain", 0.7)));
            attackStep = 1f / SoundMath.samples(params.getDouble("attack", 0.005));
            decayStep = (1 - sustain) / SoundMath.samples(params.getDouble("decay", 0.1));
            releaseSamples = SoundMath.samples(params.getDouble("release", 0.2));
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                boolean gate = in[0][i] > 0.5f;
                if (gate && !gateHigh) {
                    stage = Stage.ATTACK;
                } else if (!gate && gateHigh) {
                    stage = Stage.RELEASE;
                    releaseStep = level / releaseSamples;
                }
                gateHigh = gate;
                advance();
                out[0][i] = level;
                countIdle(stage == Stage.IDLE);
            }
        }

        private void advance() {
            switch (stage) {
                case ATTACK -> {
                    level += attackStep;
                    if (level >= 1) {
                        level = 1;
                        stage = Stage.DECAY;
                    }
                }
                case DECAY -> {
                    level -= decayStep;
                    if (level <= sustain) {
                        level = sustain;
                        stage = sustain > 0 ? Stage.SUSTAIN : Stage.IDLE;
                    }
                }
                case RELEASE -> {
                    level -= releaseStep;
                    if (level <= 0 || releaseStep == 0) {
                        level = 0;
                        stage = Stage.IDLE;
                    }
                }
                default -> {
                }
            }
        }
    }

    private static final class SegmentEnvelopeNode extends EnvelopeNode {

        private final float start;
        private final int[] durations;
        private final float[] levels;
        private boolean gateHigh;
        private boolean running;
        private int segment;
        private int elapsed;
        private float from;
        private float level;

        private SegmentEnvelopeNode(DataObject params) {
            start = (float) params.getDouble("start", 0);
            level = start;
            DataNode points = params.node().get("points");
            if (points == null || points.elementsOrSelf().isEmpty()) {
                throw new DataException("Envelope needs \"points\" as [seconds, level] pairs");
            }
            List<DataNode> elements = points.elementsOrSelf();
            durations = new int[elements.size()];
            levels = new float[elements.size()];
            for (int i = 0; i < durations.length; i++) {
                List<DataNode> point = elements.get(i).elementsOrSelf();
                if (point.size() != 2) {
                    throw new DataException("Envelope point " + i + " must be [seconds, level]");
                }
                durations[i] = SoundMath.samples(point.get(0).asNumber().doubleValue());
                levels[i] = point.get(1).asNumber().floatValue();
            }
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                boolean gate = in[0][i] > 0.5f;
                if (gate && !gateHigh) {
                    running = true;
                    segment = 0;
                    elapsed = 0;
                    from = level;
                }
                gateHigh = gate;
                if (running) {
                    advance();
                }
                out[0][i] = level;
                countIdle(!running);
            }
        }

        private void advance() {
            elapsed++;
            float progress = (float) elapsed / durations[segment];
            level = from + (levels[segment] - from) * progress;
            if (elapsed < durations[segment]) {
                return;
            }
            level = levels[segment];
            from = level;
            elapsed = 0;
            segment++;
            if (segment == durations.length) {
                running = false;
            }
        }
    }
}
