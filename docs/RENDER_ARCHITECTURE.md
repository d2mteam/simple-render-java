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
         │        └─────► trace ─────┤
         └───► importer ─────────────┘
```

| Module | Nội dung chính | Được dùng |
| --- | --- | --- |
| `core` | `math` (`Vector3f`, `Matrix4f`, `Transform`, `Rotations`, `Ray`, `Parallel`), `asset` (`MeshData`, `Shape`, `MaterialData`, `MaterialPreset`, `TextureData`, `ProceduralTexture`, `HdrImage`, `PrimitiveMeshes`), `asset.node` (`NodeGraph`, `ShaderNode`, `NodeType`, `MaterialNodes`), `asset.polygon` (`PolygonMesh`, `ModifiedMesh`, `MeshOperations`, `Bevel`, `LoopCut`, `MeshSelection`), `asset.spline` (`Spline`, `Interpolation`, `SplineOperations`), `animation` (`Rig`, `Clip`, `MeshMotion`, `Deformer`, `Armature`, `Binding`), `particle` (`EmitterSettings`, `ParticleSystem`), `scene` (`Scene`, `SceneObject`, `SceneTree`, `Light`, `Environment`, `Camera`, `Picker`, `ElementPicker`, `PostProcessSettings`, `Project`) | slf4j |
| `render` | `Renderer` và các pass, `render.gl` (wrapper OpenGL mỏng), `render.nodes` (sinh GLSL từ node), shader GLSL | `core`, LWJGL |
| `trace` | `PathTracer`, `TraceScene`, `Bvh`, `PathSampler`, `Bsdf`, `Denoiser`, `trace.nodes` (tính vật liệu node trên CPU) | `core` |
| `engine` | `Engine`, `EngineHost`, `EngineConfig`, `CapturedImage` | `core`, `trace`; `render` chỉ là `implementation` nên UI không thấy |
| `importer` | `ModelImporters` (chọn importer theo đuôi file), `ModelImporter`, `importer.obj`, `importer.gltf` (có cả `GltfModelExporter` và `ProjectFile`) | `core`, gson, GraalJS + GraalWasm (giải nén Draco) |
| `ui` | Editor JavaFX: `EditorWindow`, `viewport/` (có Edit Mode và Pose Mode), `panel/` (cây object, bảng thuộc tính), `nodes/` (node editor), `edit/` (undo), `widget/` | `engine`, `importer`, JavaFX |
| `app` | `Main`, `SimpleRenderApp`, `LaunchOptions` | `ui` |

`importer` chỉ thấy `core`, nên code đọc file không gọi được renderer hay UI.
`trace` cũng chỉ thấy `core`: nó vẽ cùng một `SceneSnapshot` như `render`, nhưng không biết gì về OpenGL.
`ArchitectureTest` kiểm tra thêm thứ tự các package bên trong `core`: `scene ─► animation ─► asset ─► math` và
`scene ─► particle ─► math`.

## 3. Dữ liệu và quy ước

- `SceneObject` là record bất biến: `id`, `parent`, `name`, `visible`, `Transform`, `ObjectContent`. Content là một trong
  năm loại: `Mesh` (mesh + vật liệu, thêm `MeshMotion` nếu có animation hoặc `Binding` nếu gắn vào xương), `Lamp` (đèn),
  `Emitter` (nguồn hạt), `Bones` (bộ xương), `Empty` (nhóm).
- Muốn sửa thì tạo bản sao: `scene.replace(object.withTransform(...))`, `material.with(m -> m.roughness = 0.2f)`.
  `Light`, `Environment`, `EmitterSettings`, `ProceduralTexture` đều có `with(...)` giống vậy. Bản sao giữ nguyên `id`,
  nên một bước undo chỉ là cặp (bản cũ, bản mới) cùng vị trí trong danh sách (`ui/edit/Document`).
- **Cây object:** object chỉ nhớ `id` của object cha, và `Transform` của nó là so với object cha. `Scene` vẫn giữ một
  danh sách phẳng; `SceneTree` dựng cây từ danh sách đó và tính ma trận thế giới của mọi object (`PlacedObject`), một
  lần sau mỗi thay đổi. Ai cần vị trí trong thế giới (snapshot, picking, khung chọn, hạt) đều hỏi nó. Nhờ vậy di chuyển
  object cha chỉ là đổi một object, và undo không cần biết gì về cây.
- **Đổi cha** (`SceneTree.moveTo`) tính lại `Transform` để object đứng yên. `Transform` không biểu diễn được hình bị xiên
  (con xoay trong một object cha co giãn không đều), nên mesh giữ phần còn dư trong `localMatrix` của nó.
- Màu luôn là RGB **tuyến tính**. UI hiện màu sRGB cho người dùng rồi đổi sang tuyến tính khi lưu.
- Trục Y hướng lên, hệ tay phải, đơn vị là mét. Ma trận là `float[16]` column-major (theo quy ước OpenGL).
- `Transform` gồm vị trí, góc xoay Euler (độ, áp theo thứ tự X rồi Y rồi Z), và scale. `Transform.of` đổi ngược từ ma
  trận, chọn bộ góc gần với góc cũ nhất.
- Đèn chiếu theo trục **-Y** cục bộ của object; nguồn hạt phát theo trục **+Y** cục bộ.
- UV (0, 0) là góc trên bên trái ảnh. Normal map theo quy ước OpenGL (xanh lá hướng lên).

## 4. Một frame

Vòng lặp nằm trong `Engine.runLoop()` trên thread `render-thread`:

```
1. áp các yêu cầu mới nhất từ UI: resize, đổi chế độ xem, post-process settings, chụp ảnh PNG
2. scene.update(dt, input)       camera di chuyển, các ParticleSystem chạy mô phỏng, đồng hồ animation chạy tiếp
3. scene.snapshot()              chép camera, môi trường, đèn, mesh (đã uốn theo animation và xương) và hạt đang hiện
4. renderer.render(snapshot)
     ScenePass             shadow map ─► environment map (chỉ khi môi trường đổi) ─► nền ─► mesh đục   → HDR target
     AmbientOcclusionPass  SSAO, nhân lên HDR target (nền, kính và hạt không bị ảnh hưởng)
     ScenePass             renderSeeThrough(): kính và object trong suốt, từ xa tới gần
     ParticlePass          hạt vẽ đè lên HDR target, mờ dần chỗ chạm vào vật thể
     PostProcessPass       DOF ─► motion blur ─► bloom ─► tone map ─► sRGB, FXAA, grain   → ảnh 8 bit
     EditOverlayPass       cạnh, đỉnh và mặt đang chọn của mesh đang sửa (không có trong ảnh PNG xuất ra)
     read back             ─► host.onFrame(pixel BGRA, width, height, camera)
5. ngủ cho tới frame kế tiếp (mặc định 60 FPS)
```

Trong `ScenePass`, object đục (`OPAQUE`, `MASK`) được vẽ trước theo thứ tự trong scene. Kính (`transmission` > 0, xem mục 8)
và object trong suốt (`BLEND`) vẽ sau, xếp chung với nhau từ xa tới gần camera. Object `BLEND` không ghi depth và dùng
alpha premultiplied để vẫn giữ được phản chiếu; phần ánh sáng nó phản chiếu thì không đi xuyên qua nó, nên rìa đục hơn ở
giữa. Kính có ghi depth, vì DOF và overlay của Edit Mode cần biết nó nằm ở đâu.
`doubleSided = false` thì bỏ mặt sau, kể cả khi object bị lật bằng scale âm.

**Chế độ xem** (`ViewMode`): `RENDERED` là các bước ở trên. Những chế độ khác bỏ bớt hậu kỳ (`Renderer.previewEffects`):

- `MATERIAL` và `NORMALS` cũng đi qua `ScenePass`, nhưng `StudioLight` thay đèn và môi trường của scene bằng một căn
  phòng có sẵn ba đèn mềm. `NORMALS` bật `uShowNormals` trong `pbr.frag`, nên vật liệu node cũng có nó.
- `SOLID` và `WIREFRAME` dùng `ShapePass` thay cho `ScenePass` và không đọc tới vật liệu. `WIREFRAME` vẽ
  `MeshData.lines()`: cạnh của các đa giác, không có những đường chỉ để cắt chúng thành tam giác. Nó không ghi depth,
  nên overlay của Edit Mode cũng hiện cả phía sau.
- Path tracing không phụ thuộc vào chế độ xem.

## 5. Thread

| Thread | Được làm | Không được làm |
| --- | --- | --- |
| JavaFX Application Thread | Dựng UI, xử lý sự kiện, sửa scene, gọi `engine.request...()` | Gọi OpenGL, chờ render thread |
| `render-thread` (của `Engine`) | Mọi lời gọi OpenGL | Đụng vào control JavaFX |
| Thread nền của UI | Đọc và ghi file, sinh texture (`LatestRunner` chỉ giữ yêu cầu mới nhất) | Gọi OpenGL |
| `path-tracer` và `path-tracer-N` | Vẽ ảnh path tracing từ một snapshot | Gọi OpenGL, đọc scene đang bị sửa |
| `bone-weights` | Tính trước xương nào kéo đỉnh nào (`Binding`) | Như trên |
| Pool chung của Java | Các phần của một vòng lặp dài trên đỉnh hoặc mặt (`Parallel.inParts`; ai gọi thì chờ tới khi xong) | Như trên |

- **UI → engine:** các hàm `request...` ghi "mong muốn mới nhất" vào `AtomicReference`; render thread lấy ra ở đầu frame.
  `engine.capture(w, h)` trả về `CompletableFuture<CapturedImage>`, render một frame ở kích thước đó mà không làm mô phỏng
  chạy tiếp.
- **Path tracing:** `engine.trace(...)` chụp snapshot ngay lúc được gọi rồi vẽ trên các thread riêng, nên viewport vẫn chạy.
  Huỷ `CompletableFuture` thì các thread đó dừng. Có bao nhiêu thread: số luồng của CPU trừ 1, hoặc trừ 2 khi có hơn 8.
- **Scene:** mọi method của `Scene` đều `synchronized`; object bất biến nên dữ liệu trả ra dùng được ngay mà không cần
  khoá. Riêng `finalSnapshot()` (ảnh xuất ra, path tracing) có thể phải chờ trọng số xương, nên nó chờ trước khi khoá.
- **Engine → UI:** `FrameView` chép pixel sang buffer riêng rồi gọi `Platform.runLater(...)`. Nếu JavaFX không theo kịp
  thì frame cũ bị bỏ, engine không bao giờ phải chờ UI. Camera của frame đi kèm, để overlay (icon đèn, khung chọn, trục)
  khớp với ảnh.

## 6. Tài nguyên GPU

`GpuResourceCache` upload mesh và texture ở lần vẽ đầu tiên, theo identity của object CPU. Thứ gì không được vẽ trong
khoảng 120 frame thì bị giải phóng; cần lại thì upload lại. Nhờ vậy kéo slider của texture tự sinh, mỗi bước tạo một
`TextureData` mới, không làm đầy bộ nhớ GPU. Sampler dùng chung theo giá trị (`SamplerData` là record).
Mỗi tư thế của một mesh có animation hay bị xương uốn, và mỗi bước rê chuột trong Edit Mode, là một `MeshData` mới. Các
bản thay nhau liên tục như vậy mang cùng một `key()`, nên bản mới được ghi đè lên buffer của bản cũ.

Những thứ khác cũng tự trả lại bộ nhớ:
- Ảnh trung gian của các pass (`RenderTargetPool`) bị xoá ngay khi có một frame không cần tới, ví dụ khi tắt một hiệu
  ứng hay đổi kích thước khung.
- Shadow map array tăng ngay khi cần thêm lớp. Khi thừa lớp suốt 120 frame thì nó thu nhỏ lại; mỗi lớp 2048² chiếm
  16 MiB.
- Ảnh HDRI trên GPU được giữ thêm 120 frame sau khi môi trường thôi dùng nó, để chuyển qua lại thì không phải upload
  lại, rồi bị xoá.
- Shader của vật liệu node (`NodeMaterials`) không được dùng trong 120 frame thì bị xoá.

Trong chế độ xem không có vật liệu, những frame đó không tính cho texture và shader; ánh sáng studio cũng có
`EnvironmentPass` riêng. Nhờ vậy quay lại `RENDERED` thì mọi thứ còn nguyên, không phải upload lại (một ảnh HDRI 4K mất
khoảng 0,15 giây).

| Texture unit | Dùng cho |
| --- | --- |
| 0–6 | Các map của vật liệu, theo thứ tự `TextureMap` (`MaterialBinder`, `material.glsl`); vật liệu node: ảnh 1–7 |
| 7–8 | Shadow map (một depth texture array, so sánh bằng phần cứng) |
| 9–10 | Environment: irradiance và specular cubemap |
| 11–30 | Vật liệu node: ảnh 8–27 (`GeneratedMaterial.textureUnit`) |
| 31 | Chỉ dùng tạm khi upload texture |
| 32–34 | Kính: ảnh và depth của những gì ở phía sau, mặt sau của chính nó (`Refraction`) |

Các pass toàn màn hình dùng chương trình shader riêng nên có thể dùng lại unit nhỏ.

### Giới hạn bộ nhớ

GPU tích hợp dùng chung RAM với cả máy, nên thứ gì lớn lên theo ý người dùng cũng có một giới hạn:

| Giới hạn | Ở đâu |
| --- | --- |
| Heap của Java: 2 GB, đổi bằng `-Pheap=4g` | `app/build.gradle` |
| Ảnh xuất ra: 2²⁴ pixel (4096 x 4096). Ở mức đó, cả chương trình chiếm khoảng 2,8 GB trên GPU tích hợp | `Engine.MAX_CAPTURE_PIXELS` |
| Undo: 100 bước, và một phần tư heap | `Document` |
| Path tracing: lấy đủ bộ nhớ cho cả ảnh ngay từ đầu, nên ảnh quá lớn thì báo lỗi ngay chứ không phải sau một giờ | `trace.Picture` |
| Build: 4 việc cùng lúc, daemon tự tắt sau 15 phút không dùng | `gradle.properties` |

## 7. Ánh sáng và môi trường

- Bề mặt phản chiếu ánh sáng theo Disney principled BRDF (`principled.glsl`, xem mục 8). `lighting.glsl` cộng ánh sáng
  trực tiếp của các đèn (tối đa 16), `environment.glsl` cộng ánh sáng gián tiếp, `pbr.frag` ghép lại thành màu của pixel.
- `intensity` của đèn là độ sáng mà một bề mặt trắng, nhám, quay thẳng về phía đèn hiển thị (trước tone mapping).
  SUN: độ sáng đó ở mọi nơi. POINT, SPOT: độ sáng đó ở khoảng cách 1 m, giảm theo 1/d², về 0 mượt tại `range`.
  AREA (hình chữ nhật trên mặt XZ cục bộ): nhìn từ xa thì như POINT; đèn càng lớn thì bóng càng mềm.
- Bóng: tất cả nằm trong một depth texture array 24 lớp. SUN dùng 4 cascade, SPOT và AREA dùng 1 lớp, POINT dùng 6.
  Hết lớp thì các đèn còn lại không có bóng (có log cảnh báo). Vật liệu `MASK` cắt lỗ trong bóng; `BLEND` và kính không
  đổ bóng.
- Môi trường (`Environment`): `COLOR`, `SKY` (bầu trời tự sinh, có mặt trời và sương mù) hoặc `HDRI` (ảnh `.hdr`
  equirectangular). Nó vừa là nền vừa chiếu sáng gián tiếp (irradiance + specular cubemap), chỉ tính lại khi môi trường đổi.
  Mặt trời của `SKY` chỉ để nhìn: ánh sáng trực tiếp đến từ một đèn SUN (scene mặc định đặt đèn này đúng hướng mặt trời).

## 8. Vật liệu và texture

- `MaterialData` là các giá trị của Disney principled BRDF (Burley 2012). Mỗi giá trị được nhân với texture tương ứng nếu
  có, nên giá trị 1 (hoặc màu trắng) giữ nguyên texture.

  | Giá trị | Ý nghĩa | Ví dụ |
  | --- | --- | --- |
  | `metallic`, `roughness` | 0 = phi kim, 1 = kim loại; 0 = gương, 1 = nhám | nhựa, kim loại |
  | `specular`, `specularTint` | Phi kim phản chiếu bao nhiêu so với mức mà chiết suất của nó cho (0,5 = đúng mức đó, 0 = không phản chiếu); phản chiếu ngả theo màu nền bao nhiêu | vải (thấp), lụa (cao) |
  | `transmission`, `ior` | Phần ánh sáng đi xuyên qua thay vì tán xạ lại; chiết suất (1,5 thì phi kim phản chiếu 4 % khi nhìn thẳng) | kính, nước, kim cương |
  | `subsurface` | Ánh sáng lan dưới bề mặt, làm mềm chỗ chuyển sáng tối | sáp |
  | `anisotropic`, `anisotropicRotation` | Highlight kéo dài theo một hướng | thép xước, lụa |
  | `sheen`, `sheenColor`, `sheenRoughness` | Sợi nhỏ bắt sáng ở rìa | nhung, len |
  | `clearcoat`, `clearcoatRoughness` | Lớp trong suốt phủ ngoài; normal map không làm nó gồ ghề | sơn xe, gỗ sơn bóng, gốm |

- `principled.glsl` khác bài báo của Disney ở hai lớp ngoài, vốn làm theo glTF và Blender 4: sheen dùng công thức vi sợi
  "Charlie", vì sheen của bài báo quá yếu để thấy được trên nhung; clearcoat mạnh như sơn thật, không phải một phần tư.
  Lớp ngoài phản chiếu bao nhiêu thì các lớp trong nhận ít đi bấy nhiêu.
- `pbr.frag` được biên dịch thành hai bản. Vật liệu có `subsurface`, `anisotropic`, `sheen`, `clearcoat` và
  `transmission` đều bằng 0 (`MaterialBinder.isSimple`) dùng bản `SIMPLE_MATERIAL`, trong đó trình biên dịch GLSL bỏ hẳn
  phần tính những thứ này. Bản thứ ba, `TRANSMISSION`, chỉ được biên dịch khi trong scene có kính.
  Ví dụ Sponza với 5 đèn ở 1920 x 1080, trên GPU tích hợp, mất khoảng 33 ms mỗi frame với bản này, và 42–50 ms nếu mọi
  vật liệu cần bản đầy đủ.
- `MaterialPreset` là các vật liệu mẫu, chia nhóm PLASTIC, METAL, FABRIC, OTHER. Mẫu nào có hoa văn thì tự sinh texture,
  không cần file ảnh.
- Mỗi `TextureSlot` có UV set (0 hoặc 1), `UvTransform` (offset, tiling, góc xoay giống `KHR_texture_transform`) và kênh
  (R, G, B, A) cho các map một giá trị.
- `ProceduralTexture` sinh ảnh lặp liền mạch ngay trên CPU: NOISE, VORONOI, BRICK, CHECKER, WEAVE (vải dệt: `detail` là số
  sợi mà một sợi dọc đi qua phía trên trước khi luồn xuống, 1 = dệt trơn, 3 = denim). Dùng cho slot `NORMAL` thì độ sáng
  của hoa văn được coi là độ cao và được đổi thành normal map; riêng BRICK và WEAVE có hình khối thật của viên gạch, sợi vải.

### Kính

`transmission.glsl` tính ánh sáng đi xuyên qua một bề mặt; phía Java là `Refraction`, do `ScenePass.renderSeeThrough` gọi:

1. Trước khi vẽ một object bằng kính, ảnh đã vẽ tới lúc đó được chép lại: màu (có mipmap) và depth. Tám object kính gần
   camera nhất có bản chép riêng, nên thấy được kính qua kính; những cái xa hơn dùng chung một bản.
2. Nếu mesh kín (cạnh nào cũng thuộc một số chẵn tam giác), mặt sau của nó được vẽ ra một ảnh riêng gồm normal và khoảng
   cách. Shader bẻ tia nhìn ở mặt trước, đi hết bề dày, rồi bẻ lần nữa ở mặt sau (Wyman 2005), hoặc phản xạ toàn phần. Mesh
   hở là một lớp mỏng, không bẻ tia.
3. Từ chỗ tia ra khỏi kính, shader dò từng bước theo bản chép depth để tìm vật mà tia chạm tới, rồi đọc màu ở đó; `roughness`
   chọn mức mipmap. Tia ra ngoài khung hình thì lấy màu của environment map.

Vì chỉ biết những gì có trong khung hình, kết quả là gần đúng; path tracing thì tính đúng. Scene không có kính thì không
tốn thêm gì.

### Vật liệu node

- `MaterialData.nodes` là một `NodeGraph` (record bất biến: các `ShaderNode` và `NodeLink`), hoặc `null` nếu vật liệu
  không dùng node. Có graph thì chỉ `alphaMode`, `alphaCutoff`, `doubleSided` còn có tác dụng; các giá trị khác vẫn được
  giữ để tắt node thì vật liệu quay về như cũ.
- `NodeType` liệt kê 39 loại node, giống tên và socket trong Blender; Javadoc của từng loại ghi công thức nó tính. Một
  socket vào không có dây thì dùng giá trị của nó; nối dây khác kiểu thì đổi kiểu như Blender (màu sang số là độ sáng
  0.2126 / 0.7152 / 0.0722, vector sang số là trung bình). `NodeGraph.canLink` không cho nối vòng, hay nối shader vào
  socket giá trị.
- `NodeShaderGenerator` chỉ viết các node có đường nối tới Material Output, node nào cũng đứng sau các node nó đọc, thành
  GLSL thay cho `material.glsl`: cùng `readSurface()` và `discardCutout()` trên `Surface` của `surface.glsl`, nên
  `pbr.frag` và `shadow_cutout.frag` không phải đổi. Các hàm dùng chung nằm trong `shaders/nodes/`.
- GLSL chỉ phụ thuộc cấu trúc của graph (loại node, dây, lựa chọn, có ảnh hay không, số stop của Color Ramp); các con số
  nằm trong `uniform vec4 uNodeConstants[]`. Nhờ vậy kéo slider không phải biên dịch lại; chỉ thêm node hay nối dây mới
  phải biên dịch (khoảng 30–50 ms, trên render thread). Ngoại lệ là số 0 ở Subsurface, Anisotropic, Sheen, Clearcoat và
  Transmission của Principled BSDF: nó được ghi thẳng vào GLSL để bỏ phần tính tốn đó, nên kéo khỏi 0 thì biên dịch lại một
  lần. Shader
  được cache theo text GLSL. Shader nào không biên dịch được thì bị ghi log một lần, và mesh được vẽ bằng vật liệu thường.
- `MaterialNodes.fromMaterial` (nút *Use Nodes*) dựng graph cho kết quả giống hệt vật liệu thường: mỗi texture thành một
  Image Texture (thêm Mapping khi có `UvTransform`, UV Map khi dùng UV set 1), các hệ số thành Math hay Mix Color. Nó
  cũng nhận texture cho những giá trị mà vật liệu thường không có slot (sheen, clearcoat, ...); importer glTF dùng cách này.

## 9. Hạt

`ParticleSystem` (trong `core`) mô phỏng trên CPU, trong world space, bằng mảng phẳng, độc lập với frame rate: phát hạt
bằng bộ tích luỹ, chia bước 20 ms, giới hạn 0,25 s sau khi bị khựng. `Scene` giữ một `ParticleSystem` cho mỗi object
`Emitter`; snapshot chứa `ParticleBatch` (13 float mỗi hạt). `ParticlePass` vẽ quad hướng về camera bằng instancing:
blending `NORMAL` được sắp từ xa tới gần, `ADDITIVE` thì không cần sắp. Bốn kiểu hạt là SOFT, SMOKE, STREAK, FLAKE.
Các mẫu có sẵn nằm ở `EmitterPreset`.

## 10. Animation

Package `animation` của `core` giữ animation của một file model, và uốn mesh trên CPU:

| Class | Việc |
| --- | --- |
| `Rig` | Cây node của file và mọi clip. Mọi mesh của model dùng chung một `Rig`, nên mỗi frame chỉ tính vị trí các node một lần |
| `Clip`, `Channel` | Một animation; mỗi channel là các keyframe (`STEP`, `LINEAR`, `CUBICSPLINE`) của vị trí, góc xoay, scale hoặc trọng số morph của một node |
| `Skin`, `MorphTarget` | Đỉnh nào đi theo xương nào; các hình dạng được trộn vào mesh |
| `MeshMotion` | Một object chuyển động thế nào: node mà nó gắn vào, skin, morph target, và clip đang chạy (-1 là tư thế nghỉ) |
| `Deformer` | Tính mesh ở một tư thế: trộn morph target trước, rồi mới tới skin |

- **Object trong scene không đổi theo thời gian.** `Scene` chỉ có một đồng hồ (`animationTime`), còn
  `Scene.shownObjects()` trả về các object như chúng đang hiện: `SceneObject.shownAt(time)` thay mesh và ma trận bằng tư
  thế lúc đó. Snapshot, việc chọn bằng chuột và khung chọn đều dùng danh sách này; undo và lưu file dùng object gốc, nên
  chúng không phải biết gì về animation.
- **Tốc độ:** `Rig` và `MeshMotion` nhớ tư thế mới nhất, nên hỏi lại cùng một lúc thì không phải tính lại. Các mesh được uốn
  song song, và mesh lớn được chia ra nhiều thread.
- **Nhiều bản của một model:** các phần của cùng một bản có cùng số `copy`, nên đổi clip ở một phần thì cả bản đổi theo.
  Nhân bản thì bản mới có số riêng.
- **UI:** `ui/Timeline` là thanh dưới khung nhìn, `ui/panel/AnimationRows` là mục *Animation* ở tab *Object*. Chạy, dừng và
  tua không nằm trong undo; đổi clip thì có.

### Xương dựng trong editor

`Rig` là cây node của một file, chỉ để chạy lại. Xương tự dựng thì cần sửa được, nên có kiểu dữ liệu riêng:

| Class | Việc |
| --- | --- |
| `Armature`, `Bone` | Bộ xương, bất biến. Mỗi xương có đầu và đuôi lúc nghỉ, xương cha, và tư thế (một `Transform` quanh đầu xương). `moves()` cho ra ma trận mà tư thế áp lên từng xương |
| `Binding` | Gắn một mesh vào các xương: chỉ nhớ mesh nằm ở đâu so với bộ xương lúc gắn, và theo mọi xương hay chỉ một xương |
| `BoneHeat` | Tính xương nào kéo đỉnh nào |
| `ArmatureOperations`, `PrimitiveArmatures` | Các phép sửa bộ xương (extrude, xoá, cắt đôi, đối xứng); khung có sẵn |

- **Ai uốn ai:** mesh có `Binding` đi theo bộ xương gần nhất ở phía trên nó trong cây (`SceneTree.armature`).
  `PlacedObject.shownAt` uốn nó ngay lúc cần vẽ, bằng cùng `Deformer` với animation của file. Object trong scene luôn giữ
  mesh lúc nghỉ, nên Edit Mode, modifier, undo và lưu file dùng nó như mesh thường.
- **Gắn và gỡ** xảy ra khi đổi cha (`Document.setParent`): mesh đi vào một bộ xương thì được gắn, đi ra thì trở lại hình
  lúc nghỉ. `SceneTree.cutOut` (xuất một phần của scene) giữ nguyên tư thế đang thấy cho mesh bị tách khỏi xương của nó.
- **Trọng số** theo cách "bone heat" của Blender (Baran và Popović 2007): mỗi đỉnh nhận nhiệt từ xương gần nó nhất, càng
  gần càng mạnh, rồi nhiệt lan dọc theo bề mặt. Vì lan theo bề mặt nên tay không kéo theo phần hông ở ngay cạnh nó. Mỗi
  xương là một hệ phương trình thưa, và các xương chạy song song. `HeatSurface` giải nó trên nhiều bề mặt thô dần cùng
  lúc (multigrid), nên mesh mịn hơn không cần thêm vòng lặp. Mỗi đỉnh giữ bốn xương mạnh nhất.
- **Trọng số là dữ liệu suy ra:** chúng không có trong undo và file dự án. `Binding` tính chúng ở nền ngay khi mesh được
  gắn, và tính lại khi mesh hoặc bộ xương lúc nghỉ đổi: khoảng 0,03 giây với 11.000 đỉnh, 0,2 giây với 41.000 và nửa
  giây với 157.000 (19 xương). Trong lúc đó `preview` cho viewport hình đã thấy trước đó, nên không có gì phải đứng lại;
  còn `bend` (xuất ảnh, ghi GLB, *Apply pose*) chờ kết quả đúng.
- So với trọng số do hoạ sĩ vẽ của hai model mẫu trong bộ Khronos (CesiumMan, Fox), đỉnh lệch trung bình 0,3 – 0,4 % kích
  thước model.

## 11. Path tracing

Module `trace` là phiên bản CPU của `ScenePass`, cho ảnh xuất ra:

```
engine.trace(w, h, settings)       chụp snapshot, rồi trên các thread path-tracer:
  TraceScene, Bvh                    mọi tam giác trong world space, và cây để tìm tam giác mà một tia chạm tới
  PathTracer                         chia ảnh thành ô 32 x 32 pixel; mỗi thread lấy từng ô cho tới khi hết
    PathSampler                      đi ngược đường của ánh sáng, từ camera vào scene
      SurfaceReader                  vật liệu ở chỗ tia chạm: PlainSurfaceReader, hoặc NodeSurfaceReader cho vật liệu node
      Bsdf                           bề mặt đó phản chiếu bao nhiêu, và tia đi tiếp theo hướng nào
      Lamps, TraceEnvironment,
      Emitters                       ánh sáng đến từ đèn, môi trường và các mặt phát sáng
  Denoiser                           làm mịn nhiễu còn lại, nhưng giữ cạnh và texture
Renderer.renderTraced              trên render thread: vẽ scene để có depth, đặt ảnh lên trên, rồi thêm hạt và hậu kỳ
```

- **Sáng giống viewport:** `Bsdf` dùng cùng công thức với `principled.glsl`, `Lamps` với `lighting.glsl`,
  `TraceEnvironment` với `sky.glsl`. Đổi công thức ở một bên thì phải đổi cả bên kia. Riêng map AO bị bỏ qua, vì path
  tracing tự tính được phần ánh sáng bị che. Hậu kỳ cũng bỏ SSAO, FXAA và motion blur.
- **Ít nhiễu:** ở mỗi chỗ chạm, `PathSampler` vừa nối thẳng tới các nguồn sáng (next event estimation), vừa đi tiếp theo
  hướng mà vật liệu phản chiếu nhiều, rồi cân hai cách với nhau (multiple importance sampling). Một tia dội
  tối đa 8 lần, và đi qua mặt kính tối đa 24 lần.
- **Không có caustic:** ánh sáng tụ lại sau kính hay gương chỉ được tìm thấy rất hiếm khi, thành các chấm trắng mà denoiser
  không xoá được. Vì vậy sau khi dội ở một bề mặt nhám, tia đi thẳng qua kính (bóng của kính có màu của kính), gương được
  coi là mờ hơn, và độ sáng của mỗi tia gián tiếp bị chặn ở một mức.
- **Vật liệu node:** `trace.nodes` tính lại các hàm GLSL trong `shaders/nodes/` bằng Java. `NodeCompiler` dịch graph thành
  một `Program`: một dãy bước đọc và ghi các thanh ghi float. `NodeSurfaceReaderTest` so từng loại node với GPU.
- Mỗi pixel có dãy số ngẫu nhiên riêng, nên ảnh không phụ thuộc vào số thread.

## 12. Đọc file model

`ModelImporters` giữ sẵn các importer và chọn theo đuôi file. File lỗi, kể cả khi thiếu thư viện, không làm sập app:
nó ghi log và ném `ModelImportException` có tên file kèm lý do, rồi editor hiện lý do đó trên thanh trạng thái.

| Importer | Đọc được |
| --- | --- |
| `importer.obj` | OBJ: nhiều object / group / `usemtl`, n-gon (kể cả đa giác lõm), chỉ số âm, tự sinh normal và UV khi thiếu; MTL: các giá trị Phong được đổi sang PBR, các giá trị PBR `Pr Pm Ps Pc Pcr aniso anisor`, các map kèm tuỳ chọn `-s -o -bm` |
| `importer.gltf` | glTF / GLB: cây node, accessor sparse, Draco, animation (node, skin, morph target), vật liệu PBR, `KHR_texture_transform`, `KHR_materials_` + `emissive_strength`, `unlit`, `ior`, `specular`, `sheen`, `clearcoat`, `anisotropy`, `transmission`, `volume` |

Vật liệu glTF có texture riêng cho specular, sheen, clearcoat, anisotropy hay transmission thì được nạp thành vật liệu
node. `KHR_materials_volume` (màu đậm dần theo bề dày) được đổi thành màu nền, như thể ánh sáng đi qua chỗ nào cũng dày
bằng nhau.

Chưa hỗ trợ: normal map riêng của clearcoat, và màu phản chiếu khác màu nền (chỉ giữ độ sáng của `specularColorFactor`, bỏ
`specularColorTexture`).

`GltfAnimationReader` chỉ tạo `MeshMotion` cho mesh mà một clip thật sự làm chuyển động; mesh khác trong file vẫn là mesh
thường và sửa được. Animation bị hỏng thì được ghi log và bỏ qua, model vẫn mở ra ở tư thế nghỉ.

Cây node của file thành cây object, bỏ những nhánh không có gì để thấy. File không có một gốc chung thì được đặt vào một
nhóm mang tên file. Mesh mà chỗ đứng do xương hay clip của file quyết định thì không nằm ở chỗ của node nó trong cây, mà
nằm ngay dưới gốc; với file do editor ghi thì nằm dưới object chứa các xương đó.

### Ghi file GLB

`GltfModelExporter` ghi mesh, vật liệu và ảnh theo đúng glTF chuẩn (`GltfMaterialWriter` làm ngược lại
`GltfMaterialLoader`). Những gì glTF không có chỗ chứa nằm trong `extras` (`GltfExtras`): `Shape` của mesh, và toàn bộ
`MaterialData` kể cả node. Mỗi phần kèm một checksum của dữ liệu chuẩn đi cùng nó: phần mềm khác sửa dữ liệu mà vẫn giữ
`extras` thì checksum không khớp, và importer dùng dữ liệu chuẩn. Thêm một giá trị vào `MaterialData` thì nó tự được ghi;
file cũ không có giá trị đó sẽ nhận giá trị của `MaterialData.DEFAULT`.

File do editor ghi (nhận ra qua `asset.generator`) giữ nguyên vị trí khi mở; model khác được đặt đứng trên sàn.

Cây object được ghi thành cây node. glTF không cho phép ma trận bị xiên, nên một mesh như vậy được ghi bằng hai node lồng
nhau có tích đúng bằng ma trận đó (`Slant`), và mở lại thì gộp về một object.

Xương, skin, morph target và mọi clip được `GltfAnimationWriter` ghi theo đúng chuẩn. Mỗi model là một cây node đặt dưới
node giữ vị trí của nó; phần nào bị dời đi riêng thì có một bản sao của cây đó, vì trong glTF, mesh có skin chỉ đi theo
xương chứ không theo node của nó. `extras` (`SavedAnimation`) chỉ nói những gì thuộc về nhau: node và clip nào là của một
`Rig`, object nào thuộc cùng một bản của model, và clip đang chọn.

Xương tự dựng (`GltfBones`) được ghi thành joint và skin ở tư thế hiện tại, nên phần mềm khác thấy đúng những gì đang
hiện. glTF không biết đuôi xương và tư thế nghỉ, nên cả `Armature` và `Binding` nằm thêm trong `extras`; chúng chỉ được
dùng khi file do chính editor ghi.

### File dự án

`ProjectFile` ghi và đọc một `Project` (record gồm các object, môi trường, `CameraPose` và `PostProcessSettings`). File
`.srp` là một GLB: các mesh đang hiện nằm ở phần glTF chuẩn, do chính code của `GltfModelExporter` ghi, còn toàn bộ scene
nằm trong `extras.simpleRender` của root. Mesh và vật liệu dùng chung chỉ được ghi một lần, và mở ra vẫn dùng chung. Ảnh
HDRI nằm trong file dưới dạng `.hdr` (`RadianceHdrWriter`).

- Đèn, nguồn hạt, môi trường, camera và post-process được ghi nguyên cả record bằng Gson, và khi đọc thì đặt lên trên các
  giá trị mặc định. Thêm một giá trị vào các record này thì nó tự được lưu; file cũ nhận giá trị mặc định.
- File có số phiên bản. Bản 2 thêm object cha và xương; bản 1 vẫn mở được.
- File được ghi ra `.part` rồi mới đổi tên, nên lưu hỏng giữa chừng không làm mất file cũ. File hỏng, file của phiên bản
  mới hơn hay GLB thường thì báo lỗi, và scene đang mở không đổi.
- `Document.isModified()` so bước undo hiện tại với bước lúc lưu, nên undo về đúng chỗ đã lưu thì coi như chưa sửa gì.
  Di chuyển camera không tính là sửa. `ProjectFiles` (menu *File*) hỏi trước khi bỏ những thay đổi chưa lưu, và lưu ở
  thread nền: dữ liệu bất biến nên trong lúc đó vẫn sửa tiếp được. Đóng cửa sổ thì chờ lần lưu cuối ghi xong.

### Tự động lưu

`ui/Autosave` ghi một bản `.srp` đầy đủ mỗi 120 giây, nếu có thay đổi mà cả file dự án lẫn bản sao trước đó chưa có.
`AutosaveFiles` giữ thư mục chứa chúng: mỗi editor đang chạy có một bản sao và một file `.lock` mà nó khoá suốt lúc
chạy, bên trong ghi đường dẫn của dự án. Hệ điều hành tự nhả khoá khi chương trình chết, kể cả khi bị `kill -9`, nên lúc
khởi động, bản sao nào có khoá không ai giữ là do một lần chết để lại. Nhờ vậy nhiều editor chạy cùng lúc không lấy nhầm
của nhau. Khôi phục thì dự án được coi là chưa lưu (`Document.markUnsaved`), và bản cũ chỉ bị xoá sau khi editor mới đã
có bản sao của riêng nó.

## 13. Edit Mode

`MeshData` là dữ liệu để vẽ: chỉ có tam giác, và một góc của khối hộp là ba đỉnh khác nhau vì ba mặt cần ba normal. Để sửa
hình thì cần hình dạng thật, đó là `PolygonMesh` (package `asset.polygon`), cũng bất biến như mọi dữ liệu khác:

- Các mặt dùng chung đỉnh. Một mặt (`Face`) có bao nhiêu góc cũng được; mỗi góc có UV của cả hai UV set, mỗi cạnh có cờ
  `sharp` cho biết phần tô bóng có bị ngắt ở đó không.
- `toMeshData()` cắt các mặt thành tam giác (`EarClipper`), tính normal và tự chiếu UV cho mặt chưa có UV. `MeshData` tạo
  ra như vậy nhớ nó được dựng từ hình nào (`shape()`), nên lần sửa sau tiếp tục từ đó. Các hình trong `PrimitiveMeshes`
  cũng được dựng từ đa giác.
- Mesh đọc từ file thì chưa có đa giác: `PolygonMesh.of` gộp các đỉnh ở cùng một chỗ, và mỗi tam giác thành một mặt.

| Class | Việc |
| --- | --- |
| `MeshOperations` | Các phép sửa: nhận mesh và vùng chọn, trả về mesh mới và vùng chọn mới (`Edited`) |
| `Inset`, `Bevel`, `LoopCut` | Các phép sửa có độ lớn thay đổi theo chuột |
| `MeshSelection`, `MeshLoops` | Những đỉnh, cạnh hoặc mặt đang chọn; tìm vòng cạnh, dải mặt và khối liền nhau để chọn |
| `ElementPicker` | Tìm đỉnh, cạnh, mặt ở dưới chuột hoặc trong khung chọn |
| `EditOverlayPass` | Vẽ cạnh, đỉnh và mặt đang chọn |
| `ui/viewport/MeshEditor` | Trạng thái của Edit Mode: đang sửa object nào, chọn phần nào |
| `ui/viewport/MeshTools` | Phím, click và nút của Edit Mode; `MeshEditor` làm phần việc còn lại |
| `ui/viewport/Transformation` | Một lần G, R, S, inset, bevel hoặc loop cut đang diễn ra, trên một `Target`: cả object (`ObjectTarget`), một phần của mesh (`MeshTarget`), khớp (`JointTarget`) hoặc xương (`PoseTarget`) |
| `ui/viewport/Gizmo`, `Dial` | Tay cầm quanh vùng chọn: vẽ và tìm cái ở dưới chuột; góc của vòng xoay đang được kéo |

- **Undo:** mỗi bước sửa thay object bằng bản có `MeshData` mới, nên `Document` không cần biết gì về Edit Mode. `MeshEditor`
  đi theo `Document` và nhớ vùng chọn của từng `MeshData`, nhờ vậy undo trả lại cả vùng chọn. Mỗi bước giữ một mesh cũ,
  nên `Document` quên các bước cũ nhất khi chúng chiếm quá một phần tư heap.
- **Chỉ chọn được thứ nhìn thấy:** `ElementPicker` tự vẽ vùng quanh chuột (hoặc khung chọn) thành một ảnh độ sâu nhỏ trên
  CPU, nên có kết quả ngay mà không phải chờ render thread. Vật liệu `BLEND` không che gì cả.
- **Tay cầm:** `Gizmo` được dựng lại cho mỗi frame, quanh tâm vùng chọn (`PartTools.pivot`, hoặc tâm của các object),
  với cùng kích thước trên màn hình ở mọi khoảng cách. Vẽ và tìm dùng chung một danh sách đường, nên thấy ở đâu thì nắm
  được ở đó. Kéo một tay cầm là bắt đầu một `Transformation` có sẵn trục, nên mọi phím trong lúc rê chuột vẫn dùng
  được. Vòng xoay thì cần thêm `Dial`: tia nhìn qua chuột cắt mặt phẳng của vòng ở đâu thì góc xoay theo tới đó, nên
  chỗ đang nắm luôn nằm dưới chuột. Khi vòng gần như chỉ còn là một đường thẳng, nó lăn dọc theo đường đó như bánh xe.
- **Overlay:** vẽ sau hậu kỳ để bloom, DOF hay tone mapping không làm đổi màu nó. Shader so khoảng cách với depth của
  scene để bỏ những gì bị che. Vị trí các đỉnh nằm trong một buffer texture (`BufferTexture`), còn cạnh, điểm và mặt chỉ
  có số của đỉnh, nên trong lúc rê chuột chỉ phải gửi lại vị trí. Cạnh ngắn hơn 10 pixel là đường một pixel chứ không
  phải dải có viền: mesh dày có hàng trăm nghìn cạnh như vậy, và dải thì vừa chậm vừa che hết mesh.
- **Modifier:** `ModifiedMesh` cũng là một `Shape`: nó giữ khối gốc (`base`, cũng là `cage()`), các trục phản chiếu và
  mức subdivision. `toMeshData()` phản chiếu trước (`Mirroring`), rồi chia nhỏ (`Subdivision`, Catmull-Clark trên mảng
  phẳng). Phép sửa nào cũng chỉ nhận và trả về `PolygonMesh`; `MeshEditor.withShape` đặt kết quả vào lại dưới các
  modifier, nên phép sửa mới không cần biết gì về chúng. Mesh không còn modifier nào thì quay về `PolygonMesh`. Chọn bằng
  chuột thì so với khối gốc và các bản phản chiếu của nó, không so với bề mặt đã làm tròn.
- **Phép sửa có độ lớn:** `of(mesh, vùng chọn)` tìm trước mọi thứ không phụ thuộc vào độ lớn, rồi `at(...)` cho ra mesh với
  một độ lớn cụ thể, mỗi lần rê chuột một lần. Với bevel, mỗi đỉnh mới là đỉnh cũ cộng một hướng nhân bề rộng, nên các mặt
  chỉ phải dựng lại khi số đoạn đổi. `BevelCorners` tìm đỉnh mới quanh từng đỉnh cũ, `BevelPatch` bo tròn chỗ nhiều cạnh
  gặp nhau.
- **Tốc độ:** trong lúc rê chuột, mesh được tính lại nhiều nhất một lần cho mỗi frame hiện ra. Các bản chỉ khác nhau ở
  vị trí đỉnh dùng chung một `PolygonMesh.Topology` (các cạnh, và những góc nào chung normal), nên mỗi lần chỉ còn vị
  trí, normal và tangent phải tính: khoảng 2 ms với 19.000 tam giác, 6 ms với 75.000 và 17 ms với 199.000. Lúc vào Edit
  Mode, `prepare()` tính sẵn phần dùng chung đó ở nền. `Bevel`, `Inset` và `LoopCut` cũng đi tiếp từ kết quả của lần
  trước. Mesh có modifier thì dựng lại cả phần được chia nhỏ: 12 ms với 65.000 tam giác được vẽ, 50 – 75 ms với 258.000.
  Giới hạn là `ModifiedMesh.MAX_TRIANGLES`.
- **Vùng chọn** là một `ElementSet`, mỗi phần tử một bit. `Set.copyOf` của Java thì phải dò qua cả dãy khi các số liền
  nhau, mất gần một giây cho mỗi frame với 100.000 đỉnh.

### Đường cong và mảng mặt cong

`Spline` (package `asset.spline`) chỉ giữ một lưới điểm điều khiển và cách nội suy. Đường cong là lưới có một hàng, được
vẽ thành ống (`Tube`); mảng có nhiều hàng.

- **Nội suy:** mỗi chỗ trên đường là trung bình có trọng số của các điểm, và các kiểu `Interpolation` chỉ khác nhau ở
  trọng số. Mảng nhân trọng số theo hai chiều: U đi dọc mỗi hàng, V đi từ hàng này sang hàng kia. Vì vậy đường cong và
  mảng dùng chung toàn bộ phép tính (`Spline.blend`).
- **Catmull-Rom** là loại centripetal: khoảng cách giữa hai điểm được tính bằng căn bậc hai độ dài, nên đường không tự
  thắt thành vòng khi có hai điểm nằm sát nhau.
- **Trong Edit Mode:** `PolygonMesh` và `Spline` cùng implement `Shape`. `cage()` là phần người dùng thấy và chọn được:
  với đa giác là chính nó, với spline là các điểm điều khiển và đường nối giữa chúng. Nhờ vậy việc chọn, vẽ overlay, G /
  R / S và undo dùng chung một đường cho cả hai; điểm điều khiển thường nằm trong ống hoặc sau mặt cong nên overlay và
  `ElementPicker` nhìn xuyên qua mọi thứ (`seeThrough`). Trong chế độ xem `WIREFRAME`, đa giác cũng vậy.
- **Phép sửa điểm** (`SplineOperations`) phải giữ cho mảng luôn là một lưới, nên chỉ thêm và bớt cả hàng hoặc cả cột.
  Phép sửa chỉ viết cho cột; với hàng thì mảng được xoay lại để hàng thành cột.

### Sửa và tạo dáng cho xương

`Viewport` không biết đang sửa mesh hay xương: nó chỉ nói chuyện với `PartTools` (phím, click, khung chọn, vùng chọn để
G / R / S), và hỏi `EditorMode` là OBJECT, EDIT hay POSE. `MeshTools` và `BoneTools` là hai bản của interface đó.

- `BoneEditor` giữ trạng thái: trong Edit Mode vùng chọn là các khớp (`Armature.Joint`), trong Pose Mode là các xương. Nó
  nhớ vùng chọn theo từng `Armature`, giống `MeshEditor`, nên undo trả lại cả vùng chọn.
- Hai xương nối liền nhau dùng chung một khớp, chỉ vì đuôi xương trước và đầu xương sau nằm đúng một chỗ; không có cờ nào
  phải giữ cho khớp với hình.
- `BoneView` vẽ xương bằng Canvas đè lên ảnh, và tìm xương ở dưới chuột. Nó không đi qua renderer, nên xương luôn thấy
  được và không bao giờ có trong ảnh xuất ra.
- Đang dựng xương hay đang sửa một mesh có xương thì `Scene.setAtRest` cho mesh đó hiện ở hình lúc nghỉ.
- `WorldTransform` là phép tính chung cho object và xương: sửa một `Transform` theo trục của thế giới, trong khi nó được
  định nghĩa trong không gian của object cha hoặc của xương cha.

## 14. Mở rộng

- **Thêm chế độ xem:** thêm một hằng vào `ViewMode`, vẽ nó trong `Renderer.render()`, rồi thêm tên và lời giải thích vào
  `ViewBar`; nó tự có trong menu của phím Z và trong tham số `--view`.
- **Thêm vật liệu mẫu:** thêm một hằng vào `MaterialPreset` và một nhánh trong `material()`; nó tự có trong menu *Preset*.
- **Thêm hoa văn tự sinh:** thêm một `ProceduralTexture.Kind` (trình biên dịch chỉ ra các `switch` còn thiếu), viết nó
  trong `ProceduralPattern`, rồi thêm tên vào `TextureEditor.Source`.
- **Thêm hiệu ứng hậu kỳ:** thêm field vào `PostProcessSettings` (và vào `copy()`, test sẽ báo nếu quên), xử lý trong
  `PostProcessPass` hoặc một pass mới, thêm control trong `ui/panel/RenderProperties`.
- **Thêm pass:** tạo class `XxxPass` trong `render` (có `render(...)` và `close()`), gọi nó trong `Renderer.render()`.
- **Thêm định dạng model:** tạo package mới trong `importer` (ví dụ `importer.fbx`), implement `ModelImporter`, rồi
  thêm nó vào danh sách trong `ModelImporters`.
- **Thêm loại node:** thêm một hằng vào `NodeType` (category, socket, setting, Javadoc ghi công thức), rồi viết GLSL cho
  nó trong class `render.nodes.<Category>Nodes` tương ứng (thiếu thì lúc sinh shader sẽ báo lỗi), và viết lại bằng Java
  trong class cùng tên của `trace.nodes` cho path tracing. Menu Shift + A tự có node mới.
- **Thêm giá trị vào vật liệu:** thêm field vào `MaterialData`, rồi dùng nó ở hai nơi: GPU (`MaterialBinder`,
  `material.glsl`, `principled.glsl`) và path tracing (`PlainSurfaceReader`, `Bsdf`). Thêm control trong
  `ui/panel/MaterialRows`; file GLB và file dự án tự có giá trị mới.
- **Thêm phép sửa mesh:** viết nó trong `MeshOperations`, gọi nó từ `MeshEditor`, rồi thêm phím trong `MeshTools.key` và
  nút trong `EditBar`. Với xương thì là `ArmatureOperations`, `BoneEditor`, `BoneTools` và `BoneBar`. Phép nào cần rê
  chuột để chọn độ lớn (như bevel) thì là một class riêng với `of` và `at`, và một `Transformation.Kind` mới.
- **Thêm kiểu nội suy:** thêm một hằng vào `Interpolation` và một nhánh tính trọng số trong `weights()`; nó tự có trong ô
  *Interpolation*, cho cả đường cong lẫn mảng.
- **Thêm khung xương có sẵn:** thêm một hàm vào `PrimitiveArmatures` và một dòng trong `AddMenu`.
- **Thêm dòng vào bảng thuộc tính:** thêm nó vào class `...Rows` tương ứng trong `ui/panel`. JavaFX mất nhiều thời gian
  để tạo control hơn hẳn so với đổi giá trị của chúng, nên `ObjectProperties` giữ bốn bộ dòng dùng gần nhất và điền lại
  chúng cho object khác cùng loại. Vì vậy một dòng không được tự nhớ gì về object đang hiện, mà phải đọc từ giá trị nó
  nhận được. Mục ít dùng thì tạo bằng `Form.section(tiêu đề, mở sẵn, khi nào hiện, dòng)`: các dòng chỉ được tạo khi mục
  mở ra.
- **Thêm loại object:** thêm một record vào `ObjectContent` (sealed), xử lý nó trong `Scene.snapshot()`, renderer,
  `ProjectFile`, cây object và bảng thuộc tính; trình biên dịch chỉ ra mọi `switch` còn thiếu.

## 15. Kiểm thử

- `./gradlew test`: một số test nhỏ cho phần dễ sai: phép tính ma trận và góc xoay, cây object, picking, undo, mô phỏng
  hạt, các phép sửa mesh và xương, nội suy đường cong và mảng, animation, đọc file `.hdr`, importer OBJ và glTF, ghi GLB
  và file dự án rồi đọc lại, tự động lưu, tay cầm, graph node và việc sửa graph trong editor. Ngoài ra có vài test
  render thật (dùng `TestRenderer`), lưu ảnh vào `render/build/renders/`; `ViewModesTest` vẽ một khối hộp trong cảnh tối
  ở cả năm chế độ xem; `NodeMaterialsTest` kiểm tra vật liệu sau *Use Nodes* cho ảnh giống vật liệu thường (sai khác
  trung bình dưới 1/255); `MaterialPresetsTest` vẽ mọi vật liệu mẫu (`material-presets.png`) và kiểm tra rằng trong một
  căn phòng trắng không mẫu nào sáng hơn tường, tức là không phản chiếu nhiều hơn ánh sáng nhận được. `PathTracerTest`
  kiểm tra điều đó cho path tracing, và `NodeSurfaceReaderTest` so vật liệu node trên CPU với GPU.
- Smoke test app thật: `./gradlew run --args="--model test.obj --max-frames 300"` sẽ tự thoát sau 300 frame;
  `--export out.png` lưu ảnh để xem.
