# Kiến trúc Simple Render

Tài liệu này giải thích các module, dữ liệu, một frame chạy ra sao, các thread nói chuyện với nhau thế nào, và cách mở rộng.

## 1. Nguyên tắc thiết kế

1. **Mỗi module một việc, một chiều phụ thuộc.** Chiều phụ thuộc do Gradle kiểm tra lúc biên dịch, không phải do quy ước.
2. **Scene là dữ liệu CPU bất biến.** Sửa object nghĩa là thay nó bằng bản sao đã sửa. Nhờ vậy undo rất đơn giản, và
   renderer đọc dữ liệu mà không cần khoá.
3. **Chỉ một class biết về thread.** `Engine` giữ render thread. `Renderer` và các pass là code đơn luồng, không có lock.
4. **Renderer chỉ đọc snapshot**, không bao giờ đọc scene đang bị UI sửa.
5. **Pass nào đổi trạng thái GL thì trả lại khi xong** (blending, depth, sampler object, texture đang bind).

## 2. Module

```
app ──► ui ──► engine ──► render ──► core
 └────► plugin-host ──► plugin-api ──► core
              plugins ──────┘
```

| Module | Nội dung chính | Được dùng |
| --- | --- | --- |
| `core` | `math` (`Vector3f`, `Matrix4f`, `Rotations`, `Ray`), `asset` (`MeshData`, `MaterialData`, `TextureData`, `ProceduralTexture`, `HdrImage`, `PrimitiveMeshes`), `asset.node` (`NodeGraph`, `ShaderNode`, `NodeType`, `MaterialNodes`), `particle` (`EmitterSettings`, `ParticleSystem`), `scene` (`Scene`, `SceneObject`, `Light`, `Environment`, `Camera`, `Picker`, `PostProcessSettings`) | slf4j |
| `render` | `Renderer` và các pass, `render.gl` (wrapper OpenGL mỏng), `render.nodes` (sinh GLSL từ node), shader GLSL | `core`, LWJGL |
| `engine` | `Engine`, `EngineHost`, `EngineConfig`, `CapturedImage` | `core`; `render` chỉ là `implementation` nên UI không thấy |
| `plugin-api` | `ModelImporter` (extension point PF4J) | `core`, PF4J |
| `plugin-host` | `ModelImportService`: nạp plugin, chọn importer theo đuôi file | `plugin-api` |
| `ui` | Editor JavaFX: `EditorWindow`, `viewport/`, `panel/`, `nodes/` (node editor), `edit/` (undo), `widget/` | `engine`, JavaFX |
| `app` | `Main`, `SimpleRenderApp`, `LaunchOptions`, `PluginModelLoader` | `ui`, `plugin-host` |

UI không biết plugin tồn tại: nó chỉ thấy interface `ui.ModelLoader`, còn `app` cài interface đó bằng `plugin-host`.
`ArchitectureTest` kiểm tra thêm thứ tự các package bên trong `core`: `scene ─► particle, asset ─► math`.

## 3. Dữ liệu và quy ước

- `SceneObject` là record bất biến: `id`, `name`, `visible`, `Transform`, `ObjectContent`. Content là một trong ba loại:
  `Mesh` (mesh + vật liệu), `Lamp` (đèn), `Emitter` (nguồn hạt).
- Muốn sửa thì tạo bản sao: `scene.replace(object.withTransform(...))`, `material.with(m -> m.roughness = 0.2f)`.
  `Light`, `Environment`, `EmitterSettings`, `ProceduralTexture` đều có `with(...)` giống vậy. Bản sao giữ nguyên `id`,
  nên một bước undo chỉ là cặp (bản cũ, bản mới) cùng vị trí trong danh sách (`ui/edit/Document`).
- Màu luôn là RGB **tuyến tính**. UI hiện màu sRGB cho người dùng rồi đổi sang tuyến tính khi lưu.
- Trục Y hướng lên, hệ tay phải, đơn vị là mét. Ma trận là `float[16]` column-major (theo quy ước OpenGL).
- `Transform` gồm vị trí, góc xoay Euler (độ, áp theo thứ tự X rồi Y rồi Z), và scale.
- Đèn chiếu theo trục **-Y** cục bộ của object; nguồn hạt phát theo trục **+Y** cục bộ.
- UV (0, 0) là góc trên bên trái ảnh. Normal map theo quy ước OpenGL (xanh lá hướng lên).

## 4. Một frame

Vòng lặp nằm trong `Engine.runLoop()` trên thread `render-thread`:

```
1. áp các yêu cầu mới nhất từ UI: resize, đổi shader, post-process settings, chụp ảnh PNG
2. scene.update(dt, input)       camera di chuyển, các ParticleSystem chạy mô phỏng
3. scene.snapshot()              chép camera, môi trường, đèn, mesh và hạt đang hiện
4. renderer.render(snapshot)
     ScenePass             shadow map ─► environment map (chỉ khi môi trường đổi) ─► nền ─► mesh   → HDR target
     AmbientOcclusionPass  SSAO, nhân lên HDR target (trước khi vẽ hạt, nền không bị ảnh hưởng)
     ParticlePass          hạt vẽ đè lên HDR target, mờ dần chỗ chạm vào vật thể
     PostProcessPass       DOF ─► motion blur ─► bloom ─► tone map ─► sRGB, FXAA, grain   → ảnh 8 bit
     read back             ─► host.onFrame(pixel BGRA, width, height, camera)
5. ngủ cho tới frame kế tiếp (mặc định 60 FPS)
```

Trong `ScenePass`, object đục (`OPAQUE`, `MASK`) được vẽ trước theo thứ tự trong scene. Object trong suốt (`BLEND`) vẽ sau,
sắp từ xa tới gần camera, không ghi depth, dùng alpha premultiplied để kính vẫn giữ được phản chiếu.
`doubleSided = false` thì bỏ mặt sau, kể cả khi object bị lật bằng scale âm.

## 5. Thread

| Thread | Được làm | Không được làm |
| --- | --- | --- |
| JavaFX Application Thread | Dựng UI, xử lý sự kiện, sửa scene, gọi `engine.request...()` | Gọi OpenGL, chờ render thread |
| `render-thread` (của `Engine`) | Mọi lời gọi OpenGL | Đụng vào control JavaFX |
| Thread nền của UI | Đọc file model và ảnh, sinh texture (`LatestRunner` chỉ giữ yêu cầu mới nhất) | Gọi OpenGL |

- **UI → engine:** các hàm `request...` ghi "mong muốn mới nhất" vào `AtomicReference`; render thread lấy ra ở đầu frame.
  `engine.capture(w, h)` trả về `CompletableFuture<CapturedImage>`, render một frame ở kích thước đó mà không làm mô phỏng
  chạy tiếp.
- **Scene:** mọi method của `Scene` đều `synchronized`; object bất biến nên dữ liệu trả ra dùng được ngay mà không cần khoá.
- **Engine → UI:** `FrameView` chép pixel sang buffer riêng rồi gọi `Platform.runLater(...)`. Nếu JavaFX không theo kịp
  thì frame cũ bị bỏ, engine không bao giờ phải chờ UI. Camera của frame đi kèm, để overlay (icon đèn, khung chọn, trục)
  khớp với ảnh.

## 6. Tài nguyên GPU

`GpuResourceCache` upload mesh và texture ở lần vẽ đầu tiên, theo identity của object CPU. Thứ gì không được vẽ trong
khoảng 120 frame thì bị giải phóng; cần lại thì upload lại. Nhờ vậy kéo slider của texture tự sinh, mỗi bước tạo một
`TextureData` mới, không làm đầy bộ nhớ GPU. Sampler dùng chung theo giá trị (`SamplerData` là record).

Những thứ khác cũng tự trả lại bộ nhớ:
- Ảnh trung gian của các pass (`RenderTargetPool`) bị xoá ngay khi có một frame không cần tới, ví dụ khi tắt một hiệu
  ứng hay đổi kích thước khung.
- Shadow map array tăng ngay khi cần thêm lớp. Khi thừa lớp suốt 120 frame thì nó thu nhỏ lại; mỗi lớp 2048² chiếm
  16 MiB.
- Ảnh HDRI trên GPU được giữ thêm 120 frame sau khi môi trường thôi dùng nó, để chuyển qua lại thì không phải upload
  lại, rồi bị xoá.
- Shader của vật liệu node (`NodeMaterials`) không được dùng trong 120 frame thì bị xoá.

| Texture unit | Dùng cho |
| --- | --- |
| 0–6 | Các map của vật liệu, theo thứ tự `TextureMap` (`MaterialBinder`, `material.glsl`); vật liệu node: ảnh 1–7 |
| 7–8 | Shadow map (một depth texture array, so sánh bằng phần cứng) |
| 9–10 | Environment: irradiance và specular cubemap |
| 11–30 | Vật liệu node: ảnh 8–27 (`GeneratedMaterial.textureUnit`) |
| 31 | Chỉ dùng tạm khi upload texture |

Các pass toàn màn hình dùng chương trình shader riêng nên có thể dùng lại unit nhỏ.

## 7. Ánh sáng và môi trường

- Shading: GGX, Smith height-correlated, Fresnel Schlick, diffuse Lambert (`pbr.frag`, `lighting.glsl`); tối đa 16 đèn.
- `intensity` của đèn là độ sáng mà một bề mặt trắng, nhám, quay thẳng về phía đèn hiển thị (trước tone mapping).
  SUN: độ sáng đó ở mọi nơi. POINT, SPOT: độ sáng đó ở khoảng cách 1 m, giảm theo 1/d², về 0 mượt tại `range`.
  AREA (hình chữ nhật trên mặt XZ cục bộ): nhìn từ xa thì như POINT; đèn càng lớn thì bóng càng mềm.
- Bóng: tất cả nằm trong một depth texture array 24 lớp. SUN dùng 4 cascade, SPOT và AREA dùng 1 lớp, POINT dùng 6.
  Hết lớp thì các đèn còn lại không có bóng (có log cảnh báo). Vật liệu `MASK` cắt lỗ trong bóng, `BLEND` không đổ bóng.
- Môi trường (`Environment`): `COLOR`, `SKY` (bầu trời tự sinh, có mặt trời và sương mù) hoặc `HDRI` (ảnh `.hdr`
  equirectangular). Nó vừa là nền vừa chiếu sáng gián tiếp (irradiance + specular cubemap), chỉ tính lại khi môi trường đổi.
  Mặt trời của `SKY` chỉ để nhìn: ánh sáng trực tiếp đến từ một đèn SUN (scene mặc định đặt đèn này đúng hướng mặt trời).

## 8. Vật liệu và texture

- `MaterialData` (PBR metallic-roughness): mỗi giá trị được nhân với texture tương ứng nếu có, nên giá trị 1 (hoặc màu
  trắng) giữ nguyên texture.
- Mỗi `TextureSlot` có UV set (0 hoặc 1), `UvTransform` (offset, tiling, góc xoay giống `KHR_texture_transform`) và kênh
  (R, G, B, A) cho các map một giá trị.
- `ProceduralTexture` sinh ảnh lặp liền mạch ngay trên CPU: NOISE, VORONOI, BRICK, CHECKER. Dùng cho slot `NORMAL` thì độ
  sáng của hoa văn được coi là độ cao và được đổi thành normal map.

### Vật liệu node

- `MaterialData.nodes` là một `NodeGraph` (record bất biến: các `ShaderNode` và `NodeLink`), hoặc `null` nếu vật liệu
  không dùng node. Có graph thì chỉ `alphaMode`, `alphaCutoff`, `doubleSided` còn có tác dụng; các giá trị khác vẫn được
  giữ để tắt node thì vật liệu quay về như cũ.
- `NodeType` liệt kê 38 loại node, giống tên và socket trong Blender; Javadoc của từng loại ghi công thức nó tính. Một
  socket vào không có dây thì dùng giá trị của nó; nối dây khác kiểu thì đổi kiểu như Blender (màu sang số là độ sáng
  0.2126 / 0.7152 / 0.0722, vector sang số là trung bình). `NodeGraph.canLink` không cho nối vòng, hay nối shader vào
  socket giá trị.
- `NodeShaderGenerator` chỉ viết các node có đường nối tới Material Output, node nào cũng đứng sau các node nó đọc, thành
  GLSL thay cho `material.glsl`: cùng `readSurface()` và `discardCutout()` trên `Surface` của `surface.glsl`, nên
  `pbr.frag` và `shadow_cutout.frag` không phải đổi. Các hàm dùng chung nằm trong `shaders/nodes/`.
- GLSL chỉ phụ thuộc cấu trúc của graph (loại node, dây, lựa chọn, có ảnh hay không, số stop của Color Ramp); các con số
  nằm trong `uniform vec4 uNodeConstants[]`. Nhờ vậy kéo slider không phải biên dịch lại; chỉ thêm node hay nối dây mới
  phải biên dịch (khoảng 30–50 ms, trên render thread). Shader được cache theo text GLSL. Shader nào không biên dịch
  được thì bị ghi log một lần, và mesh được vẽ bằng vật liệu thường.
- `MaterialNodes.fromMaterial` (nút *Use Nodes*) dựng graph cho kết quả giống hệt vật liệu thường: mỗi texture thành một
  Image Texture (thêm Mapping khi có `UvTransform`, UV Map khi dùng UV set 1), các hệ số thành Math hay Mix Color.

## 9. Hạt

`ParticleSystem` (trong `core`) mô phỏng trên CPU, trong world space, bằng mảng phẳng, độc lập với frame rate: phát hạt
bằng bộ tích luỹ, chia bước 20 ms, giới hạn 0,25 s sau khi bị khựng. `Scene` giữ một `ParticleSystem` cho mỗi object
`Emitter`; snapshot chứa `ParticleBatch` (13 float mỗi hạt). `ParticlePass` vẽ quad hướng về camera bằng instancing:
blending `NORMAL` được sắp từ xa tới gần, `ADDITIVE` thì không cần sắp. Bốn kiểu hạt là SOFT, SMOKE, STREAK, FLAKE.
Các mẫu có sẵn nằm ở `EmitterPreset`.

## 10. Plugin

Mỗi thư mục trong `plugins/` có `plugin.properties` là một plugin. PF4J nạp nó ở chế độ development từ `build/classes`,
cùng các thư viện mà task `pluginLibs` chép vào `build/plugin-libs`. Plugin hỏng hay file lỗi không làm sập app:
`ModelImportService` ghi log và ném `ModelImportException` có tên file kèm lý do.

| Plugin | Đọc được |
| --- | --- |
| `obj-plugin` | OBJ: nhiều object / group / `usemtl`, n-gon (kể cả đa giác lõm), chỉ số âm, tự sinh normal và UV khi thiếu; MTL: các giá trị Phong được đổi sang PBR, các map kèm tuỳ chọn `-s -o -bm` |
| `gltf-plugin` | glTF / GLB: cây node, accessor sparse, Draco, vật liệu PBR, `KHR_texture_transform`, `KHR_materials_emissive_strength`, `KHR_materials_unlit` |

Chưa hỗ trợ: animation, skinning, morph target.

## 11. Mở rộng

- **Thêm scene shader:** tạo `shaders/<tên>.frag` (dùng chung `mesh.vert`, `#include "material.glsl"`), thêm tên vào
  `ShaderLibrary.SCENE_SHADERS`; nó tự xuất hiện trong ô chọn view mode của UI.
- **Thêm hiệu ứng hậu kỳ:** thêm field vào `PostProcessSettings` (và vào `copy()`, test sẽ báo nếu quên), xử lý trong
  `PostProcessPass` hoặc một pass mới, thêm control trong `ui/panel/RenderProperties`.
- **Thêm pass:** tạo class `XxxPass` trong `render` (có `render(...)` và `close()`), gọi nó trong `Renderer.render()`.
- **Thêm định dạng model:** tạo plugin mới trong `plugins/`, implement `ModelImporter`, đánh dấu `@Extension`, thêm
  `plugin.properties` và `include` trong `settings.gradle`. Plugin chỉ được phụ thuộc `plugin-api`.
- **Thêm loại node:** thêm một hằng vào `NodeType` (category, socket, setting, Javadoc ghi công thức), rồi viết GLSL cho
  nó trong class `render.nodes.<Category>Nodes` tương ứng (thiếu thì lúc sinh shader sẽ báo lỗi). Menu Shift + A tự
  có node mới.
- **Thêm loại object:** thêm một record vào `ObjectContent` (sealed), xử lý nó trong `Scene.snapshot()`, renderer và
  bảng thuộc tính; trình biên dịch chỉ ra mọi `switch` còn thiếu.

## 12. Kiểm thử

- `./gradlew test`: một số test nhỏ cho phần dễ sai: phép tính ma trận và góc xoay, picking, undo, mô phỏng hạt, đọc file
  `.hdr`, importer OBJ và glTF, graph node và việc sửa graph trong editor. Ngoài ra có vài test render thật (dùng `TestRenderer`), lưu ảnh vào `render/build/renders/`;
  `NodeMaterialsTest` kiểm tra vật liệu sau *Use Nodes* cho ảnh giống vật liệu thường (sai khác trung bình dưới 1/255).
- Smoke test app thật: `./gradlew run --args="--model test.obj --max-frames 300"` sẽ tự thoát sau 300 frame;
  `--export out.png` lưu ảnh để xem.
