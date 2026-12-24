package com.simplerender.scene;

import com.simplerender.math.Vector3f;
import com.simplerender.particle.ParticleBatch;
import com.simplerender.particle.ParticleSystem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The world being rendered: a camera, an environment and a list of objects.
 *
 * <p>Thread-safe: the UI thread edits objects while the engine thread calls {@link #update}
 * and {@link #snapshot} every frame. Every method is synchronized. Objects themselves are
 * immutable, so whatever is returned from here can be used without locking.
 */
public final class Scene {
    private static final Logger logger = LoggerFactory.getLogger(Scene.class);

    private final Camera camera;
    private final CameraController cameraController = new CameraController();
    private final List<SceneObject> objects = new ArrayList<>();
    private final Map<Long, ParticleSystem> particleSystems = new HashMap<>(); // by object id
    private Environment environment = Environment.DEFAULT;
    private EditOverlay editOverlay; // null unless a mesh is being edited
    private double animationTime;
    private boolean playing;

    /** An empty scene: no objects and no lights except the sky. */
    public Scene() {
        this(new Camera());
    }

    /** Uses {@code camera} as the scene camera; don't change it directly after this. */
    public Scene(Camera camera) {
        this.camera = camera;
    }

    // ---- Every frame ------------------------------------------------------------------------

    /** Advances the simulation by one frame: moves the camera and the particles, and the clock of the animations. */
    public synchronized void update(float deltaSeconds, InputState input) {
        cameraController.update(camera, deltaSeconds, input);
        if (playing) {
            animationTime += deltaSeconds;
        }
        for (SceneObject object : objects) {
            if (object.content() instanceof ObjectContent.Emitter emitter) {
                particleSystems.computeIfAbsent(object.id(), id -> new ParticleSystem())
                        .update(deltaSeconds, emitter.settings(), object.modelMatrix());
            }
        }
    }

    /** Copies the current state for the renderer. */
    public synchronized SceneSnapshot snapshot() {
        List<SceneSnapshot.LightItem> lights = new ArrayList<>();
        List<SceneSnapshot.MeshItem> meshes = new ArrayList<>();
        List<ParticleBatch> particles = new ArrayList<>();
        for (SceneObject object : shownObjects()) {
            if (!object.visible()) {
                continue;
            }
            switch (object.content()) {
                case ObjectContent.Mesh mesh ->
                        meshes.add(new SceneSnapshot.MeshItem(mesh.mesh(), mesh.material(), object.modelMatrix()));
                case ObjectContent.Lamp lamp ->
                        lights.add(new SceneSnapshot.LightItem(lamp.light(), object.modelMatrix()));
                case ObjectContent.Emitter emitter -> {
                    ParticleSystem system = particleSystems.get(object.id());
                    if (system != null) { // null until the first update()
                        particles.add(system.snapshot());
                    }
                }
            }
        }
        return new SceneSnapshot(camera.snapshot(), environment, lights, meshes, particles, editOverlay);
    }

    // ---- Animation --------------------------------------------------------------------------

    /** Seconds on the clock that all animations follow; each clip repeats by itself. */
    public synchronized double animationTime() {
        return animationTime;
    }

    public synchronized void setAnimationTime(double seconds) {
        animationTime = seconds;
    }

    /** Whether {@link #update} moves the clock on. */
    public synchronized boolean isPlaying() {
        return playing;
    }

    public synchronized void setPlaying(boolean playing) {
        this.playing = playing;
    }

    /**
     * The objects as they look now, in the order of {@link #objects()}: the same objects, but animated meshes are
     * deformed and moved, for example to pick or frame them. Do not hand these back to {@link #replace}.
     */
    public synchronized List<SceneObject> shownObjects() {
        // Models have many meshes: bend them side by side. Each remembers its pose until the clock moves.
        objects.stream().filter(object -> object.visible() && object.isAnimated()).toList()
                .parallelStream().forEach(object -> object.shownAt(animationTime));
        return objects.stream().map(object -> object.shownAt(animationTime)).toList();
    }

    // ---- Objects ----------------------------------------------------------------------------

    /** All objects, in the order they are listed in the editor. */
    public synchronized List<SceneObject> objects() {
        return List.copyOf(objects);
    }

    public synchronized Optional<SceneObject> find(long id) {
        int index = indexOf(id);
        return index < 0 ? Optional.empty() : Optional.of(objects.get(index));
    }

    /** Position of the object in {@link #objects()}, or -1. */
    public synchronized int indexOf(long id) {
        for (int i = 0; i < objects.size(); i++) {
            if (objects.get(i).id() == id) {
                return i;
            }
        }
        return -1;
    }

    public synchronized void add(SceneObject object) {
        objects.add(object);
    }

    public synchronized void addAll(List<SceneObject> newObjects) {
        objects.addAll(newObjects);
        logger.info("Added {} object(s); scene now has {}", newObjects.size(), objects.size());
    }

    /** Puts an object at a position in the list, for example to undo {@link #remove}. */
    public synchronized void insert(int index, SceneObject object) {
        objects.add(Math.clamp(index, 0, objects.size()), object);
    }

    /** Swaps in an edited version of the object with the same id; does nothing if it is gone. */
    public synchronized void replace(SceneObject edited) {
        int index = indexOf(edited.id());
        if (index >= 0) {
            objects.set(index, edited);
        }
    }

    public synchronized void remove(long id) {
        objects.removeIf(object -> object.id() == id);
        particleSystems.remove(id);
    }

    /** What to draw over the picture while a mesh is being edited, or {@code null}. */
    public synchronized void setEditOverlay(EditOverlay editOverlay) {
        this.editOverlay = editOverlay;
    }

    // ---- Environment and camera -------------------------------------------------------------

    public synchronized Environment environment() {
        return environment;
    }

    public synchronized void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    /** The camera as it is now, for example to find out what is under the mouse. */
    public synchronized CameraSnapshot camera() {
        return camera.snapshot();
    }

    /** See {@link Camera#pose}. */
    public synchronized CameraPose cameraPose() {
        return camera.pose();
    }

    public synchronized void setCameraPose(CameraPose pose) {
        camera.setPose(pose);
    }

    /** See {@link Camera#lookAt}. */
    public synchronized void lookAt(Vector3f position, Vector3f target) {
        camera.lookAt(position, target);
    }

    /** See {@link Camera#frame}. */
    public synchronized void frameCamera(BoundingSphere area, float aspectRatio) {
        camera.frame(area, aspectRatio);
    }

    /** Sets the point that the camera orbits around. */
    public synchronized void setCameraPivot(Vector3f pivot) {
        camera.setPivot(pivot);
    }

    public synchronized float cameraMoveSpeed() {
        return camera.moveSpeed();
    }

    public synchronized void setCameraMoveSpeed(float unitsPerSecond) {
        camera.setMoveSpeed(unitsPerSecond);
    }
}
