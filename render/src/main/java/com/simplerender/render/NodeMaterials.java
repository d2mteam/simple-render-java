package com.simplerender.render;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.node.NodeGraph;
import com.simplerender.render.gl.GpuSampler;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.render.nodes.GeneratedMaterial;
import com.simplerender.render.nodes.GeneratedMaterial.ImageBinding;
import com.simplerender.render.nodes.NodeShaderGenerator;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws materials that have a node graph: the graph becomes a shader (see {@link NodeShaderGenerator}) that
 * stands in for {@code material.glsl} in the scene shader and in the shader for cut-out shadows.
 *
 * <p>A program is made for each structure of graph and kept while it is used, so moving a slider only sets
 * uniforms. A graph whose shader does not compile is reported once and drawn as the plain material.
 */
final class NodeMaterials implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(NodeMaterials.class);
    private static final String CUTOUT_FRAGMENT = "shadow_cutout.frag";

    /** The two shaders that use a material. */
    enum Pass {
        SCENE,
        CUTOUT
    }

    /** One program (or the failure to make it) of one structure. */
    private static final class Slot {
        ShaderProgram program;
        boolean failed;
        long preparedPass = -1;
    }

    private static final class Structure {
        final Slot scene = new Slot();
        final Slot cutout = new Slot();
        long lastUsedFrame;
        boolean reported;
    }

    private final GpuResourceCache resources;
    // The generated text is made once per graph object: the editor makes a new graph for every change.
    private final IdleCache<NodeGraph, GeneratedMaterial> generated =
            new IdleCache<>(NodeShaderGenerator::generate, graph -> { }, graph -> 0, Long.MAX_VALUE);
    private final Map<String, Structure> structures = new HashMap<>();
    private String sceneFragment;
    private Consumer<ShaderProgram> sceneInit = program -> { };
    private Pass pass = Pass.SCENE;
    private Consumer<ShaderProgram> setup = program -> { };
    private long passNumber;
    private long frame;
    private int boundImages;

    NodeMaterials(GpuResourceCache resources) {
        this.resources = resources;
    }

    /**
     * Sets which fragment shader draws the scene, e.g. {@code pbr.frag}. Programs made for another one are
     * deleted. {@code init} runs on every new scene program, to assign the texture units of its other maps.
     */
    void setSceneShader(String fragmentFile, Consumer<ShaderProgram> init) {
        structures.values().forEach(structure -> close(structure.scene));
        sceneFragment = fragmentFile;
        sceneInit = init;
    }

    /** Starts a drawing pass; {@code setup} gets each program once, in use, before the first draw it makes. */
    void beginPass(Pass pass, Consumer<ShaderProgram> setup) {
        this.pass = pass;
        this.setup = setup;
        passNumber++;
    }

    /**
     * The program that draws the material's graph in this pass, in use and set up; {@code null} when the
     * material has no graph or its shader does not compile, so the plain material is to be drawn.
     */
    ShaderProgram program(MaterialData material) {
        if (material.nodes() == null) {
            return null;
        }
        GeneratedMaterial graph = generated.get(material.nodes());
        Structure structure = structures.computeIfAbsent(graph.source(), source -> new Structure());
        structure.lastUsedFrame = frame;
        Slot slot = pass == Pass.SCENE ? structure.scene : structure.cutout;
        if (slot.program == null && !slot.failed) {
            compile(structure, slot, graph);
        }
        if (slot.program == null) {
            return null;
        }
        slot.program.use();
        if (slot.preparedPass != passNumber) {
            slot.preparedPass = passNumber;
            setup.accept(slot.program);
        }
        return slot.program;
    }

    /** Whether light can pass through the material, which has a graph. */
    boolean isTransmissive(MaterialData material) {
        return generated.get(material.nodes()).transmissive();
    }

    /** Sets the numbers, the alpha mode and the images of the material. {@code program} must be in use. */
    void bind(ShaderProgram program, MaterialData material) {
        GeneratedMaterial graph = generated.get(material.nodes());
        program.setVec4Array("uNodeConstants", graph.constants());
        program.setInt("uAlphaMode", material.alphaMode().ordinal());
        program.setFloat("uAlphaCutoff", material.alphaCutoff());
        for (int i = 0; i < graph.images().size(); i++) {
            ImageBinding image = graph.images().get(i);
            int unit = GeneratedMaterial.textureUnit(i);
            resources.texture(image.texture()).bind(unit);
            resources.sampler(image.sampler()).bind(unit);
        }
        boundImages = Math.max(boundImages, graph.images().size());
    }

    /** Removes the sampler objects that {@link #bind} left on the texture units. Call at the end of every pass. */
    void unbind() {
        for (int i = 0; i < boundImages; i++) {
            GpuSampler.unbind(GeneratedMaterial.textureUnit(i));
        }
        boundImages = 0;
    }

    /** Called once at the end of every frame: deletes the programs that were not used for a while. */
    void endFrame() {
        generated.endFrame();
        structures.values().removeIf(structure -> {
            boolean idle = frame - structure.lastUsedFrame > IdleCache.MAX_IDLE_FRAMES;
            if (idle) {
                close(structure.scene);
                close(structure.cutout);
            }
            return idle;
        });
        frame++;
    }

    @Override
    public void close() {
        structures.values().forEach(structure -> {
            close(structure.scene);
            close(structure.cutout);
        });
        structures.clear();
        generated.close();
    }

    private void compile(Structure structure, Slot slot, GeneratedMaterial graph) {
        boolean scene = pass == Pass.SCENE;
        try {
            slot.program = ShaderLibrary.load("mesh.vert", scene ? sceneFragment : CUTOUT_FRAGMENT, graph.source());
            slot.program.use();
            for (int i = 0; i < graph.images().size(); i++) {
                slot.program.setInt("uImage" + i, GeneratedMaterial.textureUnit(i));
            }
            if (scene) {
                sceneInit.accept(slot.program);
            }
        } catch (RuntimeException e) {
            if (slot.program != null) {
                slot.program.close();
                slot.program = null;
            }
            slot.failed = true;
            if (!structure.reported) {
                structure.reported = true;
                logger.error("A node material does not compile; its meshes are drawn as plain materials: {}",
                        e.getMessage());
            }
        }
    }

    private static void close(Slot slot) {
        if (slot.program != null) {
            slot.program.close();
        }
        slot.program = null;
        slot.failed = false;
        slot.preparedPass = -1;
    }
}
