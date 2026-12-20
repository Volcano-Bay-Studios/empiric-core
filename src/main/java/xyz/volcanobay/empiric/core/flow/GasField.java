package xyz.volcanobay.empiric.core.flow;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.Arrays;

/**
 * Gas moving between the cells of one sealed space. Each cell holds moles of every species and one temperature, and
 * each face between two cells holds one velocity, from its first cell to its second. A step is an explicit compressible
 * finite volume scheme. Face velocities follow the pressure difference, gravity and a drag, then mass and heat move
 * upwind through the faces. Moles of every species and the heat {@code Σ n·c·T} are conserved exactly, apart from
 * rounding. Not thread-safe, but separate fields may step on separate threads.
 */
public final class GasField {

    /**
     * The gas constant in J/(mol·K), the same value the chemistry volumes use.
     */
    public static final double R = 8.314;

    private static final double EMPTY = 1.0E-12;
    private static final double MAX_EXCHANGE = 0.2;
    /**
     * The most a face moves toward one upstream neighbour's velocity in one pass of carrying velocity along.
     */
    private static final double MAX_ADVECTION = 0.5;
    /**
     * The most mass an opening passes, as a share of {@code ρ·c} of the gas upstream. Choked flow through a throat
     * carries {@code ρ*·c* = 0.5787·ρ·c} for γ = 1.4.
     */
    private static final double CHOKE = 0.5787;
    /**
     * A speed in m/s added to the flow through a hole when working out its loss. A real hole also loses energy in
     * proportion to the speed through it, from viscosity and the sound it gives off, which a purely quadratic loss misses.
     * Without it a room breached through a small hole hums at its bottle note for many seconds after it has vented.
     */
    private static final double HOLE_LOSS_SPEED = 3;
    /**
     * The share of a sharp-edged hole a jet through it narrows to, with the hole much smaller than the cells either side.
     */
    private static final double CONTRACTION = 0.61;

    private final int cells;
    private final int faces;
    private final double[] volume;
    private final double[] height;
    private final int[] faceA;
    private final int[] faceB;
    private final double[] area;
    private final double[] distance;
    private final double[] rise;
    private final double[] velocity;
    private final int[] pairA;
    private final int[] pairB;
    private final double[] pairInverseSpacing;
    private final int[] pairJoinA;
    private final int[] pairJoinB;
    private final int[] lineA;
    private final int[] lineB;
    private final double[] lineInverseSpacing;
    private final double[] lineToFirst;
    private final double[] lineToSecond;
    private final double[] pairToFirst;
    private final double[] pairToSecond;
    private final double[] pairShearFirst;
    private final double[] pairShearSecond;
    private final double[] viscous;
    private final double[] carried;
    private final double[] carriedShare;
    private final double[] meanVelocity;
    private final double[] temperature;
    private final double[] pressure;
    private final double[] density;
    private final double[] capacity;
    private final double[] sound;
    private final double[] outflow;
    private final double[] heatChange;
    private final double[] length;
    private final double[] stiffness;
    private final double[] divergence;
    private final double[] inverseDistance;
    private final double[] slope;
    private final double[] loss;
    private final double[] edgeStiffness;

    private int species;
    private double[] molarMass;
    private double[] heatCapacity;
    private double[] moles;
    private double[] molesChange;
    private double maxSpeed;

    private int boundaries;
    private final IntArrayList freeBoundaries = new IntArrayList();
    private boolean[] boundaryUsed = new boolean[0];
    private int[] boundaryCell = new int[0];
    private double[] boundaryArea = new double[0];
    private double[] boundaryOpen = new double[0];
    private double[] boundaryDistance = new double[0];
    private double[] boundaryRise = new double[0];
    private double[] boundaryFan = new double[0];
    private int[] boundaryLink = new int[0];
    private int[] boundaryBehind = new int[0];
    private int[] boundaryFront = new int[0];
    private double[] boundarySign = new double[0];
    private boolean[] boundaryFree = new boolean[0];
    private double[] boundaryVelocity = new double[0];
    private double[] boundaryMean = new double[0];
    private boolean[] reservoir = new boolean[0];
    private double[] ghostVolume = new double[0];
    private double[] ghostTemperature = new double[0];
    private double[] ghostPressure = new double[0];
    private double[] ghostDensity = new double[0];
    private double[] ghostSound = new double[0];
    private double[] ghostMoles = new double[0];
    private double[] crossed = new double[0];
    private double[] crossedHeat = new double[0];

    private GasField(Builder builder) {
        this.cells = builder.volume.size();
        this.faces = builder.faceA.size();
        this.volume = builder.volume.toDoubleArray();
        this.height = builder.height.toDoubleArray();
        this.faceA = builder.faceA.toIntArray();
        this.faceB = builder.faceB.toIntArray();
        this.area = builder.area.toDoubleArray();
        this.distance = builder.distance.toDoubleArray();
        this.rise = builder.rise.toDoubleArray();
        this.velocity = new double[faces];
        this.pairA = builder.pairA.toIntArray();
        this.pairB = builder.pairB.toIntArray();
        this.pairInverseSpacing = builder.pairSpacing.toDoubleArray();
        for (int pair = 0; pair < pairInverseSpacing.length; pair++) {
            pairInverseSpacing[pair] = 1 / pairInverseSpacing[pair];
        }
        this.pairJoinA = builder.pairJoinA.toIntArray();
        this.pairJoinB = builder.pairJoinB.toIntArray();
        this.lineA = builder.lineA.toIntArray();
        this.lineB = builder.lineB.toIntArray();
        this.lineInverseSpacing = builder.lineSpacing.toDoubleArray();
        for (int line = 0; line < lineInverseSpacing.length; line++) {
            lineInverseSpacing[line] = 1 / lineInverseSpacing[line];
        }
        this.lineToFirst = new double[lineA.length];
        this.lineToSecond = new double[lineA.length];
        for (int line = 0; line < lineA.length; line++) {
            lineToFirst[line] = builder.weighByArea ? Math.min(1, area[lineB[line]] / area[lineA[line]]) : 1;
            lineToSecond[line] = builder.weighByArea ? Math.min(1, area[lineA[line]] / area[lineB[line]]) : 1;
        }
        this.pairToFirst = new double[pairA.length];
        this.pairToSecond = new double[pairA.length];
        this.pairShearFirst = new double[pairA.length];
        this.pairShearSecond = new double[pairA.length];
        for (int pair = 0; pair < pairA.length; pair++) {
            double first = area[pairA[pair]];
            double second = area[pairB[pair]];
            pairToFirst[pair] = builder.weighByArea ? Math.min(1, second / first) : 1;
            pairToSecond[pair] = builder.weighByArea ? Math.min(1, first / second) : 1;
            pairShearFirst[pair] = builder.weighByArea ? 2 * second / (first + second) : 1;
            pairShearSecond[pair] = builder.weighByArea ? 2 * first / (first + second) : 1;
        }
        this.viscous = new double[faces];
        this.carried = new double[faces];
        this.carriedShare = new double[faces];
        this.meanVelocity = new double[faces];
        this.temperature = new double[cells];
        this.pressure = new double[cells];
        this.density = new double[cells];
        this.capacity = new double[cells];
        this.sound = new double[cells];
        this.outflow = new double[cells];
        this.heatChange = new double[cells];
        this.length = new double[cells];
        for (int cell = 0; cell < cells; cell++) {
            length[cell] = Math.max(0.5, Math.min(2.0, Math.cbrt(volume[cell])));
        }
        this.divergence = new double[cells];
        this.inverseDistance = new double[faces];
        this.slope = new double[faces];
        for (int face = 0; face < faces; face++) {
            inverseDistance[face] = 1 / distance[face];
            slope[face] = rise[face] / distance[face];
        }
        this.loss = new double[faces];
        this.edgeStiffness = new double[cells];
        for (int face = 0; face < faces; face++) {
            double cross = Math.min(length[faceA[face]] * length[faceA[face]], length[faceB[face]] * length[faceB[face]]);
            double ratio = Math.min(1, area[face] / cross);
            double contraction = CONTRACTION + (1 - CONTRACTION) * ratio * ratio * ratio;
            double open = Math.max(0, 1 / contraction - ratio);
            loss[face] = open * open;
        }
        this.stiffness = new double[cells];
        for (int face = 0; face < faces; face++) {
            stiffness[faceA[face]] += area[face] / (volume[faceA[face]] * distance[face]);
            stiffness[faceB[face]] += area[face] / (volume[faceB[face]] * distance[face]);
        }
        for (int cell = 0; cell < cells; cell++) {
            stiffness[cell] = Math.sqrt(stiffness[cell]);
        }
        this.molarMass = new double[0];
        this.heatCapacity = new double[0];
        this.moles = new double[0];
        this.molesChange = new double[0];
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Adds a species to every cell, with none of it yet.
     *
     * @param mass     Molar mass in kg/mol
     * @param capacity Molar heat capacity in J/(mol·K)
     * @return The species' index
     */
    public int addSpecies(double mass, double capacity) {
        int index = species;
        int next = species + 1;
        double[] grown = new double[cells * next];
        for (int cell = 0; cell < cells; cell++) {
            System.arraycopy(moles, cell * species, grown, cell * next, species);
        }
        moles = grown;
        molesChange = new double[cells * next];
        ghostMoles = restride(ghostMoles, boundaryUsed.length, species, next);
        crossed = restride(crossed, boundaryUsed.length, species, next);
        molarMass = Arrays.copyOf(molarMass, next);
        heatCapacity = Arrays.copyOf(heatCapacity, next);
        molarMass[index] = mass;
        heatCapacity[index] = capacity;
        species = next;
        return index;
    }

    /**
     * Changes a species' molar mass (kg/mol) and molar heat capacity (J/(mol·K)), as when a mixture changes.
     */
    public void setSpecies(int species, double mass, double capacity) {
        molarMass[species] = mass;
        heatCapacity[species] = capacity;
    }

    /**
     * Multiplies the moles of one species in every cell. Temperatures stay.
     */
    public void scaleSpecies(int species, double factor) {
        for (int cell = 0; cell < cells; cell++) {
            moles[cell * this.species + species] *= factor;
        }
    }

    public int cellCount() {
        return cells;
    }

    public int faceCount() {
        return faces;
    }

    public int speciesCount() {
        return species;
    }

    /**
     * A cell's gas space in m³.
     */
    public double volume(int cell) {
        return volume[cell];
    }

    /**
     * The height of a cell's centre in m.
     */
    public double height(int cell) {
        return height[cell];
    }

    public int faceA(int face) {
        return faceA[face];
    }

    public int faceB(int face) {
        return faceB[face];
    }

    /**
     * A face's open area in m².
     */
    public double faceArea(int face) {
        return area[face];
    }

    /**
     * A face's velocity in m/s, positive from its first cell to its second.
     */
    public double velocity(int face) {
        return velocity[face];
    }

    /**
     * A face's velocity in m/s averaged over the substeps of the last step. Sound waves ringing faster than a step
     * cancel out of it, so it shows the flow a step actually carried.
     */
    public double meanVelocity(int face) {
        return meanVelocity[face];
    }

    public double moles(int cell, int species) {
        return moles[cell * this.species + species];
    }

    /**
     * All the gas moles of a cell.
     */
    public double moles(int cell) {
        double total = 0;
        int base = cell * species;
        for (int s = 0; s < species; s++) {
            total += moles[base + s];
        }
        return total;
    }

    /**
     * A cell's temperature in K.
     */
    public double temperature(int cell) {
        return temperature[cell];
    }

    /**
     * A cell's pressure in Pa.
     */
    public double pressure(int cell) {
        return volume[cell] > 0 ? moles(cell) * R * temperature[cell] / volume[cell] : 0;
    }

    /**
     * A cell's density in kg/m³.
     */
    public double density(int cell) {
        double mass = 0;
        int base = cell * species;
        for (int s = 0; s < species; s++) {
            mass += moles[base + s] * molarMass[s];
        }
        return volume[cell] > 0 ? mass / volume[cell] : 0;
    }

    /**
     * The heat capacity of a cell's gas in J/K.
     */
    public double heatCapacity(int cell) {
        double total = 0;
        int base = cell * species;
        for (int s = 0; s < species; s++) {
            total += moles[base + s] * heatCapacity[s];
        }
        return total;
    }

    public double totalMoles(int species) {
        double total = 0;
        for (int cell = 0; cell < cells; cell++) {
            total += moles[cell * this.species + species];
        }
        return total;
    }

    /**
     * The heat held by the gas, {@code Σ n·c·T} in J.
     */
    public double energy() {
        double total = 0;
        for (int cell = 0; cell < cells; cell++) {
            total += heatCapacity(cell) * temperature[cell];
        }
        return total;
    }

    /**
     * Fills {@code out} with the fastest speed through any face of each cell, in m/s.
     */
    public void cellSpeeds(double[] out) {
        Arrays.fill(out, 0, cells, 0);
        for (int face = 0; face < faces; face++) {
            double speed = Math.abs(velocity[face]);
            out[faceA[face]] = Math.max(out[faceA[face]], speed);
            out[faceB[face]] = Math.max(out[faceB[face]], speed);
        }
    }

    /**
     * The fastest face speed of the last step, in m/s.
     */
    public double maxSpeed() {
        return maxSpeed;
    }

    /**
     * Drives a face like a fan. The face moves at least {@code speed} towards the side its sign points to, and a face
     * already moving faster that way keeps its velocity. The next step still holds it below the speed of sound.
     *
     * @param speed In m/s, positive from the face's first cell to its second
     */
    /**
     * Sets a face's velocity in m/s, and its mean over the last step, such as to carry it over from a field this one replaces.
     */
    public void setVelocity(int face, double velocity) {
        this.velocity[face] = velocity;
        meanVelocity[face] = velocity;
    }

    public void push(int face, double speed) {
        if (speed > 0) {
            velocity[face] = Math.max(velocity[face], speed);
        } else if (speed < 0) {
            velocity[face] = Math.min(velocity[face], speed);
        }
    }

    /**
     * The mass of gas a face carries in kg, the mean density of its two cells over the box between their centres.
     */
    public double faceMass(int face) {
        return 0.5 * (density(faceA[face]) + density(faceB[face])) * area[face] * distance[face];
    }

    /**
     * Adds momentum to a face, as a jet blowing into its gas does. Its velocity changes by the change over its
     * {@link #faceMass}, and the result stays within {@code limit} either way.
     *
     * @param change In m/s, positive from the face's first cell to its second
     * @param limit  The fastest the face may move in m/s, at most the speed of sound
     */
    public void kick(int face, double change, double limit) {
        double next = velocity[face] + change;
        velocity[face] = Math.max(-limit, Math.min(limit, next));
    }

    /**
     * Opens a cell to something outside the field, such as a pipe, a vacuum, another space or the open air, through a
     * boundary face. The face is stepped like any other, against a ghost on its far side that starts as an empty
     * reservoir. Set the ghost with {@link #setGhost} or {@link #setReservoir}. Steady flow through it follows
     * {@code ΔP = ½·ρ·v²}, and the mass it passes is capped at choked flow.
     *
     * @param area     Open area in m², already multiplied by any discharge coefficient
     * @param distance Distance from the cell's centre to the ghost's in m, more than 0
     * @param rise     How much higher the ghost's centre sits than the cell's, in m
     * @return The boundary's id, valid until {@link #removeBoundary}
     */
    public int addBoundary(int cell, double area, double distance, double rise) {
        if (!(distance > 0)) {
            throw new IllegalArgumentException("a boundary needs a distance");
        }
        int id = freeBoundaries.isEmpty() ? boundaries++ : freeBoundaries.popInt();
        if (id >= boundaryUsed.length) {
            growBoundaries(Math.max(4, boundaryUsed.length * 2));
        }
        boundaryUsed[id] = true;
        boundaryCell[id] = cell;
        boundaryArea[id] = area;
        boundaryOpen[id] = area;
        boundaryDistance[id] = distance;
        boundaryRise[id] = rise;
        boundaryFan[id] = 0;
        boundaryLink[id] = -1;
        boundaryBehind[id] = -1;
        boundaryFront[id] = -1;
        boundarySign[id] = 1;
        boundaryFree[id] = false;
        boundaryVelocity[id] = 0;
        boundaryMean[id] = 0;
        reservoir[id] = true;
        ghostVolume[id] = 1;
        ghostTemperature[id] = temperature[cell] > 0 ? temperature[cell] : 293.15;
        Arrays.fill(ghostMoles, id * species, (id + 1) * species, 0);
        Arrays.fill(crossed, id * species, (id + 1) * species, 0);
        crossedHeat[id] = 0;
        refreshGhost(id, Settings.DEFAULT.gamma());
        return id;
    }

    /**
     * Closes a boundary. Its id may be handed out again.
     */
    public void removeBoundary(int id) {
        if (id < 0 || id >= boundaries || !boundaryUsed[id]) {
            return;
        }
        boundaryUsed[id] = false;
        boundaryVelocity[id] = 0;
        boundaryMean[id] = 0;
        freeBoundaries.add(id);
    }

    public boolean hasBoundary(int id) {
        return id >= 0 && id < boundaries && boundaryUsed[id];
    }

    public int boundaryCell(int id) {
        return boundaryCell[id];
    }

    /**
     * Changes a boundary's open area in m², already multiplied by any discharge coefficient.
     */
    public void setBoundaryArea(int id, double area) {
        boundaryArea[id] = area;
        boundaryOpen[id] = area;
    }

    /**
     * Puts a space of its own behind a boundary, such as a pipe or another field's cell. Its gas changes as gas
     * crosses, within the step, so a small space fills without overshooting.
     *
     * @param moles  Moles of each species of this field
     * @param kelvin Its temperature
     * @param volume Its gas space in m³, more than 0
     */
    public void setGhost(int id, double[] moles, double kelvin, double volume) {
        boundaryLink[id] = -1;
        reservoir[id] = false;
        ghostVolume[id] = Math.max(1.0E-6, volume);
        ghostTemperature[id] = Math.max(0.01, kelvin);
        for (int s = 0; s < species; s++) {
            ghostMoles[id * species + s] = s < moles.length ? Math.max(0, moles[s]) : 0;
        }
        refreshGhost(id, Settings.DEFAULT.gamma());
    }

    /**
     * Puts a reservoir behind a boundary that no flow changes, such as the open air or a vacuum.
     *
     * @param pressure  In Pa, 0 for a vacuum
     * @param kelvin    Its temperature
     * @param fractions The share of each species of this field in its gas
     */
    public void setReservoir(int id, double pressure, double kelvin, double[] fractions) {
        boundaryLink[id] = -1;
        reservoir[id] = true;
        ghostVolume[id] = 1;
        ghostTemperature[id] = Math.max(0.01, kelvin);
        double sum = 0;
        for (int s = 0; s < species && s < fractions.length; s++) {
            sum += Math.max(0, fractions[s]);
        }
        double concentration = Math.max(0, pressure) / (R * ghostTemperature[id]);
        for (int s = 0; s < species; s++) {
            double fraction = sum > 0 && s < fractions.length ? Math.max(0, fractions[s]) / sum : 0;
            ghostMoles[id * species + s] = fraction * concentration;
        }
        refreshGhost(id, Settings.DEFAULT.gamma());
    }

    /**
     * Puts another cell of this field behind a boundary, such as the far side of a fan or a duct inside one room. The
     * face then works like one between the two cells, against that cell's gas as it is in each substep, and the gas
     * it passes moves straight between them. What crosses is still counted in {@link #crossed}, though it never left
     * the field.
     */
    public void setLink(int id, int cell) {
        boundaryLink[id] = cell;
        reservoir[id] = false;
        boundaryRise[id] = height[cell] - height[boundaryCell[id]];
        refreshGhost(id, Settings.DEFAULT.gamma());
    }

    /**
     * The cell a boundary is linked to, or -1.
     */
    public int boundaryLink(int id) {
        return boundaryLink[id];
    }

    /**
     * Drives a boundary like a fan, adding {@code pascals} to the pressure pushing gas out of the field.
     */
    public void setFan(int id, double pascals) {
        boundaryFan[id] = pascals;
    }

    /**
     * Moles of one species that left the field through a boundary in the last step, negative when they came in.
     */
    public double crossed(int id, int species) {
        return crossed[id * this.species + species];
    }

    /**
     * Heat {@code n·c·T} in J that left the field through a boundary in the last step, negative when it came in.
     */
    public double crossedHeat(int id) {
        return crossedHeat[id];
    }

    /**
     * Moles of one species behind a boundary, per m³ for a reservoir.
     */
    public double ghostMoles(int id, int species) {
        return ghostMoles[id * this.species + species];
    }

    public double ghostTemperature(int id) {
        return ghostTemperature[id];
    }

    public double ghostPressure(int id) {
        return ghostPressure[id];
    }

    /**
     * A boundary's full area in m².
     */
    public double boundaryArea(int id) {
        return boundaryArea[id];
    }

    /**
     * A boundary's velocity in m/s, positive out of the field.
     */
    public double boundaryVelocity(int id) {
        return boundaryVelocity[id];
    }

    /**
     * Sets the faces a boundary trades momentum with, so a stream runs through it instead of stopping at it.
     *
     * @param behind The face on the far side of the boundary's cell, in line with it, or -1
     * @param front  For a linked boundary, the face past the linked cell in line with it, or -1
     * @param sign   1 when those faces' positive direction is out through the boundary, -1 when it is the other way
     */
    public void setBoundaryLine(int id, int behind, int front, double sign) {
        boundaryBehind[id] = behind;
        boundaryFront[id] = front;
        boundarySign[id] = sign;
    }

    /**
     * Marks a boundary as a line through open gas rather than a hole, so gas leaves through it without the loss or the
     * choking of an opening. Gas coming in still pays {@code ½·ρ·v²} to get moving from the still gas behind it, or a
     * draught through a field's open sides would cost nothing and never die.
     */
    public void setBoundaryFree(int id, boolean free) {
        boundaryFree[id] = free;
    }

    /**
     * Sets a boundary's velocity in m/s, positive out of the field, such as to carry it over from a field this one replaces.
     */
    public void setBoundaryVelocity(int id, double velocity) {
        boundaryVelocity[id] = velocity;
        boundaryMean[id] = velocity;
    }

    /**
     * A boundary's velocity in m/s averaged over the substeps of the last step, positive out of the field.
     */
    public double meanBoundaryVelocity(int id) {
        return boundaryMean[id];
    }

    private void growBoundaries(int capacity) {
        int old = boundaryUsed.length;
        boundaryUsed = Arrays.copyOf(boundaryUsed, capacity);
        boundaryCell = Arrays.copyOf(boundaryCell, capacity);
        boundaryArea = Arrays.copyOf(boundaryArea, capacity);
        boundaryOpen = Arrays.copyOf(boundaryOpen, capacity);
        boundaryDistance = Arrays.copyOf(boundaryDistance, capacity);
        boundaryRise = Arrays.copyOf(boundaryRise, capacity);
        boundaryFan = Arrays.copyOf(boundaryFan, capacity);
        boundaryLink = Arrays.copyOf(boundaryLink, capacity);
        Arrays.fill(boundaryLink, old, capacity, -1);
        boundaryBehind = Arrays.copyOf(boundaryBehind, capacity);
        boundaryFront = Arrays.copyOf(boundaryFront, capacity);
        boundarySign = Arrays.copyOf(boundarySign, capacity);
        boundaryFree = Arrays.copyOf(boundaryFree, capacity);
        boundaryVelocity = Arrays.copyOf(boundaryVelocity, capacity);
        boundaryMean = Arrays.copyOf(boundaryMean, capacity);
        reservoir = Arrays.copyOf(reservoir, capacity);
        ghostVolume = Arrays.copyOf(ghostVolume, capacity);
        ghostTemperature = Arrays.copyOf(ghostTemperature, capacity);
        ghostPressure = Arrays.copyOf(ghostPressure, capacity);
        ghostDensity = Arrays.copyOf(ghostDensity, capacity);
        ghostSound = Arrays.copyOf(ghostSound, capacity);
        crossedHeat = Arrays.copyOf(crossedHeat, capacity);
        ghostMoles = restride(ghostMoles, old, species, species, capacity);
        crossed = restride(crossed, old, species, species, capacity);
    }

    private static double[] restride(double[] array, int rows, int oldStride, int newStride) {
        return restride(array, rows, oldStride, newStride, rows);
    }

    private static double[] restride(double[] array, int rows, int oldStride, int newStride, int newRows) {
        double[] grown = new double[newRows * newStride];
        for (int row = 0; row < rows; row++) {
            System.arraycopy(array, row * oldStride, grown, row * newStride, Math.min(oldStride, newStride));
        }
        return grown;
    }

    private void refreshGhost(int id, double gamma) {
        int link = boundaryLink[id];
        if (link >= 0) {
            ghostTemperature[id] = temperature[link];
            ghostPressure[id] = pressure[link];
            ghostDensity[id] = density[link];
            ghostSound[id] = sound[link];
            return;
        }
        double total = 0;
        double mass = 0;
        int base = id * species;
        for (int s = 0; s < species; s++) {
            double amount = ghostMoles[base + s];
            total += amount;
            mass += amount * molarMass[s];
        }
        ghostPressure[id] = total * R * ghostTemperature[id] / ghostVolume[id];
        ghostDensity[id] = mass / ghostVolume[id];
        ghostSound[id] = total > EMPTY && mass > 0 ? Math.sqrt(gamma * R * ghostTemperature[id] * total / mass) : 0;
    }

    /**
     * Fills every cell with the given gas at rest, at one temperature, spread so the pressure falls with height as it
     * does in still air. Replaces whatever the cells held.
     *
     * @param totals  Moles of each species over the whole field
     * @param kelvin  The temperature of every cell
     * @param gravity In m/s²
     */
    public void fill(double[] totals, double kelvin, double gravity) {
        double sum = 0;
        double mass = 0;
        for (int s = 0; s < species; s++) {
            sum += totals[s];
            mass += totals[s] * molarMass[s];
        }
        double meanMass = sum > 0 ? mass / sum : 0;
        double base = Double.POSITIVE_INFINITY;
        for (int cell = 0; cell < cells; cell++) {
            base = Math.min(base, height[cell]);
        }
        double[] weight = new double[cells];
        double weights = 0;
        for (int cell = 0; cell < cells; cell++) {
            weight[cell] = volume[cell] * Math.exp(-meanMass * gravity * (height[cell] - base) / (R * kelvin));
            weights += weight[cell];
        }
        Arrays.fill(velocity, 0);
        for (int cell = 0; cell < cells; cell++) {
            temperature[cell] = kelvin;
            double share = weights > 0 ? weight[cell] / weights : 0;
            for (int s = 0; s < species; s++) {
                moles[cell * species + s] = totals[s] * share;
            }
        }
    }

    /**
     * Adds gas of one species to a cell, arriving at the given temperature.
     */
    public void add(int cell, int species, double amount, double kelvin) {
        double heat = heatCapacity(cell) * temperature[cell] + amount * heatCapacity[species] * kelvin;
        moles[cell * this.species + species] += amount;
        double after = heatCapacity(cell);
        temperature[cell] = after > EMPTY ? heat / after : kelvin;
    }

    /**
     * Adds gas of one species to every cell by its share of the volume.
     */
    public void addEverywhere(int species, double amount, double kelvin) {
        double total = 0;
        for (int cell = 0; cell < cells; cell++) {
            total += volume[cell];
        }
        if (total <= 0) {
            return;
        }
        for (int cell = 0; cell < cells; cell++) {
            add(cell, species, amount * volume[cell] / total, kelvin);
        }
    }

    /**
     * Takes gas of one species out of every cell in proportion to what each holds. Temperatures stay.
     */
    public void remove(int species, double amount) {
        double total = totalMoles(species);
        if (total <= 0 || amount <= 0) {
            return;
        }
        double keep = 1 - Math.min(1, amount / total);
        for (int cell = 0; cell < cells; cell++) {
            moles[cell * this.species + species] *= keep;
        }
    }

    /**
     * Sets how many moles of one species a cell holds. Its temperature stays.
     */
    public void setMoles(int cell, int species, double amount) {
        moles[cell * this.species + species] = Math.max(0, amount);
    }

    public void setTemperature(int cell, double kelvin) {
        temperature[cell] = Math.max(0.01, kelvin);
    }

    /**
     * Adds heat to a cell's gas, or takes it away when negative. An empty cell is left alone.
     */
    public void addHeat(int cell, double joules) {
        double total = heatCapacity(cell);
        if (total > EMPTY) {
            temperature[cell] = Math.max(0.01, temperature[cell] + joules / total);
        }
    }

    /**
     * Moves every cell's temperature by the same amount.
     */
    public void shiftTemperature(double kelvin) {
        for (int cell = 0; cell < cells; cell++) {
            temperature[cell] = Math.max(0.01, temperature[cell] + kelvin);
        }
    }

    /**
     * Moves the gas on by {@code dt} seconds, in as many substeps as the fastest face needs to stay stable, up to the
     * settings' cap.
     *
     * @return The number of substeps taken
     */
    public int step(double dt, Settings settings) {
        if (cells == 0 || dt <= 0) {
            return 0;
        }
        refresh(settings);
        Arrays.fill(edgeStiffness, 0);
        for (int id = 0; id < boundaries; id++) {
            if (boundaryUsed[id]) {
                int cell = boundaryCell[id];
                double c = Math.max(sound[cell], ghostSound[id]);
                edgeStiffness[cell] += c * c * boundaryArea[id] / (volume[cell] * boundaryDistance[id]);
                int link = boundaryLink[id];
                if (link >= 0) {
                    edgeStiffness[link] += c * c * boundaryArea[id] / (volume[link] * boundaryDistance[id]);
                }
            }
        }
        double fastest = 0;
        for (int cell = 0; cell < cells; cell++) {
            fastest = Math.max(fastest, cellRate(cell));
        }
        for (int face = 0; face < faces; face++) {
            fastest = Math.max(fastest, 2 * Math.abs(velocity[face]) / distance[face]);
        }
        for (int id = 0; id < boundaries; id++) {
            if (boundaryUsed[id]) {
                fastest = Math.max(fastest, Math.max(ghostRate(id), 2 * Math.abs(boundaryVelocity[id]) / boundaryDistance[id]));
            }
        }
        int substeps = (int) Math.min(settings.maxSubsteps(), Math.max(1, Math.ceil(dt * fastest / settings.courant())));
        double h = dt / substeps;
        double allowed = settings.courant() / h;
        for (int id = 0; id < boundaries; id++) {
            if (boundaryUsed[id]) {
                int cell = boundaryCell[id];
                double share = 1;
                double rate = cellRate(cell);
                if (rate > allowed && edgeStiffness[cell] > 0) {
                    double interior = sound[cell] * sound[cell] * stiffness[cell] * stiffness[cell];
                    double left = (allowed * allowed - interior) / edgeStiffness[cell];
                    share = Math.min(1, Math.max(left, Math.pow(allowed / rate, 2)));
                }
                double ghost = ghostRate(id) * h;
                if (ghost > settings.courant()) {
                    share = Math.min(share, Math.pow(settings.courant() / ghost, 2));
                }
                boundaryOpen[id] = boundaryArea[id] * share;
            }
        }
        advect(dt, settings);
        Arrays.fill(divergence, 0);
        for (int face = 0; face < faces; face++) {
            double flow = velocity[face] * area[face];
            divergence[faceA[face]] += flow;
            divergence[faceB[face]] -= flow;
        }
        Arrays.fill(crossed, 0);
        Arrays.fill(crossedHeat, 0);
        for (int id = 0; id < boundaries; id++) {
            boundaryMean[id] = 0;
            if (boundaryUsed[id]) {
                divergence[boundaryCell[id]] += boundaryVelocity[id] * boundaryOpen[id];
                if (boundaryLink[id] >= 0) {
                    divergence[boundaryLink[id]] -= boundaryVelocity[id] * boundaryOpen[id];
                }
            }
        }
        shear(dt, settings);
        Arrays.fill(meanVelocity, 0);
        double weight = 1.0 / substeps;
        for (int i = 0; i < substeps; i++) {
            accelerate(h, settings);
            for (int face = 0; face < faces; face++) {
                meanVelocity[face] += velocity[face] * weight;
            }
            for (int id = 0; id < boundaries; id++) {
                boundaryMean[id] += boundaryVelocity[id] * weight;
            }
            transport(h, settings);
        }
        maxSpeed = 0;
        for (int face = 0; face < faces; face++) {
            maxSpeed = Math.max(maxSpeed, Math.abs(velocity[face]));
        }
        for (int id = 0; id < boundaries; id++) {
            if (boundaryUsed[id]) {
                maxSpeed = Math.max(maxSpeed, Math.abs(boundaryVelocity[id]));
            }
        }
        return substeps;
    }

    private void refresh(Settings settings) {
        for (int cell = 0; cell < cells; cell++) {
            refresh(cell, settings.gamma());
        }
        for (int id = 0; id < boundaries; id++) {
            if (boundaryUsed[id]) {
                refreshGhost(id, settings.gamma());
            }
        }
    }

    /** How fast sound rings through a boundary, as a cell's stiffness does, with a space behind it adding its own. */
    /**
     * How fast sound rings in a cell, in 1/s, through its interior faces and its boundaries together.
     */
    private double cellRate(int cell) {
        return Math.sqrt(sound[cell] * sound[cell] * stiffness[cell] * stiffness[cell] + edgeStiffness[cell]);
    }

    /**
     * How fast sound rings in a finite ghost through its boundary, in 1/s, or 0 for a reservoir.
     */
    private double ghostRate(int id) {
        if (reservoir[id] || boundaryLink[id] >= 0) {
            return 0;
        }
        return Math.max(sound[boundaryCell[id]], ghostSound[id]) * Math.sqrt(boundaryArea[id] / (ghostVolume[id] * boundaryDistance[id]));
    }

    private void refresh(int cell, double gamma) {
        double total = 0;
        double mass = 0;
        double heat = 0;
        int base = cell * species;
        for (int s = 0; s < species; s++) {
            double amount = moles[base + s];
            total += amount;
            mass += amount * molarMass[s];
            heat += amount * heatCapacity[s];
        }
        capacity[cell] = heat;
        pressure[cell] = total * R * temperature[cell] / volume[cell];
        density[cell] = mass / volume[cell];
        sound[cell] = total > EMPTY && mass > 0 ? Math.sqrt(gamma * R * temperature[cell] * total / mass) : 0;
    }

    /**
     * Damps sound waves with a bulk viscosity. A cell being squeezed pushes back, and one being stretched pulls, by
     * {@code κ·ρ·c·L} times its rate of compression. Slow flows barely compress anything, so they are left alone.
     * The rate comes from the face velocities of the last transport.
     */
    private void damp(Settings settings) {
        double viscosity = settings.bulkViscosity();
        for (int cell = 0; cell < cells; cell++) {
            pressure[cell] -= viscosity * density[cell] * sound[cell] * length[cell] * divergence[cell] / volume[cell];
        }
    }

    private void accelerate(double h, Settings settings) {
        damp(settings);
        double gravity = settings.gravity();
        double damping = 1 / (1 + h * settings.drag());
        for (int face = 0; face < faces; face++) {
            int a = faceA[face];
            int b = faceB[face];
            double rho = 0.5 * (density[a] + density[b]);
            if (rho <= EMPTY) {
                velocity[face] = 0;
                continue;
            }
            double accel = (pressure[a] - pressure[b]) * inverseDistance[face] / rho - gravity * slope[face];
            double v = velocity[face];
            double next = (v + h * accel) / (1 + h * loss[face] * 0.5 * (Math.abs(v) + HOLE_LOSS_SPEED) * inverseDistance[face]) * damping;
            double limit = loss[face] > 0 ? CHOKE * (next >= 0 ? sound[a] : sound[b]) : Math.max(sound[a], sound[b]);
            velocity[face] = Math.max(-limit, Math.min(limit, next));
        }
        for (int id = 0; id < boundaries; id++) {
            if (!boundaryUsed[id]) {
                continue;
            }
            int cell = boundaryCell[id];
            double rho = 0.5 * (density[cell] + ghostDensity[id]);
            if (rho <= EMPTY) {
                boundaryVelocity[id] = 0;
                continue;
            }
            double v = boundaryVelocity[id];
            double accel = (pressure[cell] - ghostPressure[id] + boundaryFan[id]) / (rho * boundaryDistance[id]) - gravity * boundaryRise[id] / boundaryDistance[id];
            double exit = boundaryFree[id] && v >= 0 ? 0 : h * 0.5 * Math.abs(v) / boundaryDistance[id];
            double next = (v + h * accel) / (1 + exit) * damping;
            double limit = (boundaryFree[id] ? 1 : CHOKE) * (next >= 0 ? sound[cell] : ghostSound[id]);
            boundaryVelocity[id] = Math.max(-limit, Math.min(limit, next));
        }
    }

    /**
     * Damps shear between side by side faces with an eddy viscosity that grows with the shear, as in a Smagorinsky
     * model. Air churned into small eddies, as after a blast, loses them in a fraction of a second, while the gentle
     * shear of a draught or a rising plume is barely touched. Each pair trades velocity evenly, so momentum is kept.
     * Eddies die over tenths of a second, so this runs once a step rather than every substep.
     */
    private void shear(double h, Settings settings) {
        double eddy = settings.eddyViscosity();
        if (eddy <= 0 || pairA.length == 0) {
            return;
        }
        Arrays.fill(viscous, 0);
        for (int pair = 0; pair < pairA.length; pair++) {
            int first = pairA[pair];
            int second = pairB[pair];
            double difference = velocity[second] - velocity[first];
            double exchange = Math.min(MAX_EXCHANGE, h * eddy * Math.abs(difference) * pairInverseSpacing[pair]) * difference;
            viscous[first] += exchange * pairShearFirst[pair];
            viscous[second] -= exchange * pairShearSecond[pair];
        }
        for (int face = 0; face < faces; face++) {
            velocity[face] += viscous[face];
        }
    }

    /**
     * Carries velocity along with the gas, so a stream runs on downstream and draws in the air beside it. Each face moves
     * toward the velocity of the faces upstream of it, in line and side by side, as first-order upwind {@code (u·∇)v}.
     * Every new velocity is a weighted mean of old ones, so this makes no new high or low and leaves still gas still. The
     * carrying velocity is the last step's mean, so sound ringing faster than a step doesn't pump momentum around.
     */
    private void advect(double dt, Settings settings) {
        double strength = settings.advection();
        if (strength <= 0) {
            return;
        }
        double fastest = 0;
        for (int line = 0; line < lineA.length; line++) {
            fastest = Math.max(fastest, Math.abs(0.5 * (meanVelocity[lineA[line]] + meanVelocity[lineB[line]])) * lineInverseSpacing[line]);
        }
        for (int pair = 0; pair < pairA.length; pair++) {
            if (pairJoinA[pair] >= 0) {
                fastest = Math.max(fastest, Math.abs(0.5 * (meanVelocity[pairJoinA[pair]] + meanVelocity[pairJoinB[pair]])) * pairInverseSpacing[pair]);
            }
        }
        for (int id = 0; id < boundaries; id++) {
            if (boundaryUsed[id] && boundaryBehind[id] >= 0) {
                fastest = Math.max(fastest, Math.abs(boundaryMean[id]) * inverseDistance[boundaryBehind[id]]);
            }
        }
        if (fastest <= 0) {
            return;
        }
        int passes = (int) Math.min(settings.maxSubsteps(), Math.max(1, Math.ceil(dt * strength * fastest / MAX_ADVECTION)));
        double h = dt * strength / passes;
        for (int pass = 0; pass < passes; pass++) {
            advectPass(h);
        }
    }

    private void advectPass(double h) {
        Arrays.fill(carried, 0);
        Arrays.fill(carriedShare, 0);
        for (int line = 0; line < lineA.length; line++) {
            int first = lineA[line];
            int second = lineB[line];
            double u = 0.5 * (meanVelocity[first] + meanVelocity[second]);
            int to = u > 0 ? second : first;
            int from = u > 0 ? first : second;
            double share = Math.min(MAX_ADVECTION, h * Math.abs(u) * lineInverseSpacing[line]) * (u > 0 ? lineToSecond[line] : lineToFirst[line]);
            carried[to] += share * (velocity[from] - velocity[to]);
            carriedShare[to] += share;
        }
        for (int pair = 0; pair < pairA.length; pair++) {
            if (pairJoinA[pair] < 0) {
                continue;
            }
            double u = 0.5 * (meanVelocity[pairJoinA[pair]] + meanVelocity[pairJoinB[pair]]);
            int to = u > 0 ? pairB[pair] : pairA[pair];
            int from = u > 0 ? pairA[pair] : pairB[pair];
            double share = Math.min(MAX_ADVECTION, h * Math.abs(u) * pairInverseSpacing[pair]) * (u > 0 ? pairToSecond[pair] : pairToFirst[pair]);
            carried[to] += share * (velocity[from] - velocity[to]);
            carriedShare[to] += share;
        }
        for (int id = 0; id < boundaries; id++) {
            if (!boundaryUsed[id]) {
                continue;
            }
            double sign = boundarySign[id];
            double outward = boundaryMean[id];
            int behind = boundaryBehind[id];
            if (behind >= 0) {
                double u = 0.5 * (outward + sign * meanVelocity[behind]);
                double share = Math.min(MAX_ADVECTION, h * Math.abs(u) * inverseDistance[behind]);
                if (u > 0) {
                    boundaryVelocity[id] += share * (sign * velocity[behind] - boundaryVelocity[id]);
                } else {
                    carried[behind] += share * (sign * boundaryVelocity[id] - velocity[behind]);
                    carriedShare[behind] += share;
                }
            }
            int front = boundaryFront[id];
            if (front >= 0 && outward > 0) {
                double share = Math.min(MAX_ADVECTION, h * outward * inverseDistance[front]);
                carried[front] += share * (sign * boundaryVelocity[id] - velocity[front]);
                carriedShare[front] += share;
            }
        }
        for (int face = 0; face < faces; face++) {
            if (carriedShare[face] > 0) {
                velocity[face] += carried[face] / Math.max(1, carriedShare[face]);
            }
        }
    }

    private void transport(double h, Settings settings) {
        Arrays.fill(outflow, 0);
        Arrays.fill(divergence, 0);
        for (int face = 0; face < faces; face++) {
            double rate = velocity[face] * area[face];
            divergence[faceA[face]] += rate;
            divergence[faceB[face]] -= rate;
            if (rate > 0) {
                outflow[faceA[face]] += rate * h / volume[faceA[face]];
            } else if (rate < 0) {
                outflow[faceB[face]] -= rate * h / volume[faceB[face]];
            }
        }
        for (int id = 0; id < boundaries; id++) {
            if (!boundaryUsed[id]) {
                continue;
            }
            double rate = boundaryVelocity[id] * boundaryOpen[id];
            int link = boundaryLink[id];
            divergence[boundaryCell[id]] += rate;
            if (link >= 0) {
                divergence[link] -= rate;
            }
            if (rate > 0) {
                outflow[boundaryCell[id]] += rate * h / volume[boundaryCell[id]];
            } else if (rate < 0 && link >= 0) {
                outflow[link] -= rate * h / volume[link];
            }
        }
        double limit = settings.outflowLimit();
        for (int cell = 0; cell < cells; cell++) {
            outflow[cell] = outflow[cell] > limit ? limit / outflow[cell] : 1;
        }
        Arrays.fill(molesChange, 0);
        Arrays.fill(heatChange, 0);
        double gamma = settings.gamma();
        for (int face = 0; face < faces; face++) {
            double flow = velocity[face] * area[face] * h;
            if (flow == 0) {
                continue;
            }
            int donor = flow > 0 ? faceA[face] : faceB[face];
            int receiver = flow > 0 ? faceB[face] : faceA[face];
            double fraction = Math.abs(flow) / volume[donor] * outflow[donor];
            int from = donor * species;
            int to = receiver * species;
            double heat = 0;
            for (int s = 0; s < species; s++) {
                double moved = moles[from + s] * fraction;
                molesChange[from + s] -= moved;
                molesChange[to + s] += moved;
                heat += moved * heatCapacity[s];
            }
            heat *= temperature[donor];
            heatChange[donor] -= heat;
            heatChange[receiver] += heat;
        }
        for (int id = 0; id < boundaries; id++) {
            if (boundaryUsed[id]) {
                carry(id, boundaryVelocity[id] * boundaryOpen[id] * h, limit, gamma);
            }
        }
        for (int cell = 0; cell < cells; cell++) {
            double heat = capacity[cell] * temperature[cell] + heatChange[cell];
            int base = cell * species;
            double after = 0;
            for (int s = 0; s < species; s++) {
                moles[base + s] += molesChange[base + s];
                after += moles[base + s] * heatCapacity[s];
            }
            if (after > EMPTY) {
                temperature[cell] = heat / after;
            }
            refresh(cell, gamma);
        }
        for (int id = 0; id < boundaries; id++) {
            if (boundaryUsed[id] && boundaryLink[id] >= 0) {
                refreshGhost(id, gamma);
            }
        }
    }

    /**
     * Moves gas through one boundary in a substep, out of the cell into the ghost when {@code flow} is positive. A space
     * behind the boundary gives or takes the gas, a reservoir stays as it is.
     */
    private void carry(int id, double flow, double limit, double gamma) {
        if (flow == 0) {
            return;
        }
        int cell = boundaryCell[id];
        int base = cell * species;
        int ghost = id * species;
        int link = boundaryLink[id];
        if (link >= 0) {
            carryLinked(id, cell, link, flow);
            return;
        }
        boolean space = !reservoir[id];
        double ghostCapacity = 0;
        for (int s = 0; s < species; s++) {
            ghostCapacity += ghostMoles[ghost + s] * heatCapacity[s];
        }
        double ghostHeat = ghostCapacity * ghostTemperature[id];
        double heat = 0;
        if (flow > 0) {
            double fraction = flow / volume[cell] * outflow[cell];
            for (int s = 0; s < species; s++) {
                double moved = moles[base + s] * fraction;
                molesChange[base + s] -= moved;
                crossed[ghost + s] += moved;
                heat += moved * heatCapacity[s];
                if (space) {
                    ghostMoles[ghost + s] += moved;
                }
            }
            heat *= temperature[cell];
            heatChange[cell] -= heat;
            crossedHeat[id] += heat;
            ghostHeat += heat;
        } else {
            double fraction = -flow / ghostVolume[id];
            if (space && fraction > limit) {
                fraction = limit;
            }
            for (int s = 0; s < species; s++) {
                double moved = ghostMoles[ghost + s] * fraction;
                molesChange[base + s] += moved;
                crossed[ghost + s] -= moved;
                heat += moved * heatCapacity[s];
                if (space) {
                    ghostMoles[ghost + s] -= moved;
                }
            }
            heat *= ghostTemperature[id];
            heatChange[cell] += heat;
            crossedHeat[id] -= heat;
            ghostHeat -= heat;
        }
        if (space) {
            double after = 0;
            for (int s = 0; s < species; s++) {
                after += ghostMoles[ghost + s] * heatCapacity[s];
            }
            if (after > EMPTY) {
                ghostTemperature[id] = Math.max(0.01, ghostHeat / after);
            }
            refreshGhost(id, gamma);
        }
    }

    /**
     * Moves gas through a linked boundary in a substep, from its cell to the linked one when {@code flow} is positive.
     */
    private void carryLinked(int id, int cell, int link, double flow) {
        int donor = flow > 0 ? cell : link;
        int receiver = flow > 0 ? link : cell;
        double fraction = Math.abs(flow) / volume[donor] * outflow[donor];
        int from = donor * species;
        int to = receiver * species;
        int ghost = id * species;
        double sign = flow > 0 ? 1 : -1;
        double heat = 0;
        for (int s = 0; s < species; s++) {
            double moved = moles[from + s] * fraction;
            molesChange[from + s] -= moved;
            molesChange[to + s] += moved;
            crossed[ghost + s] += sign * moved;
            heat += moved * heatCapacity[s];
        }
        heat *= temperature[donor];
        heatChange[donor] -= heat;
        heatChange[receiver] += heat;
        crossedHeat[id] += sign * heat;
    }

    /**
     * How a field steps.
     *
     * @param gravity       Downward acceleration in m/s²
     * @param drag          Linear drag on face velocities in 1/s
     * @param maxSubsteps   The most substeps one step takes, however fast the gas
     * @param courant       How far into the stable range a substep goes. A cell's sound oscillates at {@code c·√(ΣA/(V·d))}
     *                      over its faces, and a substep times that rate stays under this, 2 being the edge of stable
     * @param outflowLimit  The most of a cell's gas that may leave it in one substep
     * @param gamma         The ratio of heat capacities, for the speed of sound
     * @param bulkViscosity How strongly sound waves are damped, about 0.5 for a wave to die out in a few crossings
     * @param eddyViscosity How strongly shear between side by side faces is damped, the squared Smagorinsky constant.
     *                      Two faces trade velocity at {@code eddyViscosity·|Δv|/spacing} per second. 0 turns it off
     * @param advection     How strongly velocity is carried along with the gas, 1 in full and 0 for none
     */
    public record Settings(double gravity, double drag, int maxSubsteps, double courant, double outflowLimit,
                           double gamma, double bulkViscosity,
                           double eddyViscosity, double advection) {

        public static final Settings DEFAULT = new Settings(9.81, 0.2, 24, 1.0, 0.5, 1.4, 0.15, 0.1, 1);
    }

    /**
     * Collects the cells and faces of a field.
     */
    public static final class Builder {

        private final DoubleArrayList volume = new DoubleArrayList();
        private final DoubleArrayList height = new DoubleArrayList();
        private final IntArrayList faceA = new IntArrayList();
        private final IntArrayList faceB = new IntArrayList();
        private final DoubleArrayList area = new DoubleArrayList();
        private final DoubleArrayList distance = new DoubleArrayList();
        private final DoubleArrayList rise = new DoubleArrayList();
        private final IntArrayList pairA = new IntArrayList();
        private final IntArrayList pairB = new IntArrayList();
        private final DoubleArrayList pairSpacing = new DoubleArrayList();
        private final IntArrayList pairJoinA = new IntArrayList();
        private final IntArrayList pairJoinB = new IntArrayList();
        private final IntArrayList lineA = new IntArrayList();
        private final IntArrayList lineB = new IntArrayList();
        private final DoubleArrayList lineSpacing = new DoubleArrayList();
        private boolean weighByArea;

        private Builder() {
        }

        /**
         * Makes faces of different sizes trade velocity by area, for a field whose cells come in several sizes. A large
         * face takes only its share from each small face beside it, and shear between them keeps momentum.
         */
        public Builder weighByArea() {
            weighByArea = true;
            return this;
        }

        /**
         * @param volume Gas space in m³, more than 0
         * @param height Height of the centre in m
         * @return The cell's index
         */
        public int cell(double volume, double height) {
            if (!(volume > 0)) {
                throw new IllegalArgumentException("a cell needs some gas space");
            }
            this.volume.add(volume);
            this.height.add(height);
            return this.volume.size() - 1;
        }

        /**
         * Joins two cells.
         *
         * @param area     Open area in m²
         * @param distance Distance between the centres along the face's axis in m, more than 0
         */
        public Builder face(int a, int b, double area, double distance) {
            if (!(distance > 0)) {
                throw new IllegalArgumentException("a face needs a distance");
            }
            faceA.add(a);
            faceB.add(b);
            this.area.add(area);
            this.distance.add(distance);
            rise.add(height.getDouble(b) - height.getDouble(a));
            return this;
        }

        /**
         * Marks two faces on the same axis as side by side, whose cells are joined to each other, so shear between them
         * is damped.
         *
         * @param first   A face's index, in the order faces were added
         * @param second  Another face's index
         * @param spacing Distance between the faces' centres in m, more than 0
         */
        public Builder pair(int first, int second, double spacing) {
            if (!(spacing > 0)) {
                throw new IllegalArgumentException("a face pair needs a spacing");
            }
            pairA.add(first);
            pairB.add(second);
            pairSpacing.add(spacing);
            pairJoinA.add(-1);
            pairJoinB.add(-1);
            return this;
        }

        /**
         * Pairs two side by side faces like {@link #pair(int, int, double)}, and lets velocity be carried between them by
         * the gas moving through the two faces that join their sides, positive from the first face toward the second.
         */
        public Builder pair(int first, int second, double spacing, int joinA, int joinB) {
            pair(first, second, spacing);
            pairJoinA.set(pairJoinA.size() - 1, joinA);
            pairJoinB.set(pairJoinB.size() - 1, joinB);
            return this;
        }

        /**
         * Marks two faces as one after the other on an axis, the first's second cell being the second's first.
         */
        public Builder line(int first, int second, double spacing) {
            if (!(spacing > 0)) {
                throw new IllegalArgumentException("a face line needs a spacing");
            }
            lineA.add(first);
            lineB.add(second);
            lineSpacing.add(spacing);
            return this;
        }

        public GasField build() {
            return new GasField(this);
        }
    }
}
