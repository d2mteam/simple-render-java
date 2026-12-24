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
         └───► importer ─────────────┘
```

| Module | Nội dung chính | Được dùng |
| --- | --- | --- |
| `core` | `math` (`Vector3f`, `Matrix4f`, `Rotations`, `Ray`), `asset` (`MeshData`, `Shape`, `MaterialData`, `MaterialPreset`, `TextureData`, `ProceduralTexture`, `HdrImage`, `PrimitiveMeshes`), `asset.node` (`NodeGraph`, `ShaderNode`, `NodeType`, `MaterialNodes`), `asset.polygon` (`PolygonMesh`, `MeshOperations`, `MeshSelection`), `asset.spline` (`Spline`, `Interpolation`, `SplineOperations`), `particle` (`EmitterSettings`, `ParticleSystem`), `scene` (`Scene`, `SceneObject`, `Light`, `Environment`, `Camera`, `Picker`, `ElementPicker`, `PostProcessSettings`) | slf4j |
| `render` | `Renderer` và các pass, `render.gl` (wrapper OpenGL mỏng), `render.nodes` (sinh GLSL từ node), shader GLSL | `core`, LWJGL |
| `engine` | `Engine`, `EngineHost`, `EngineConfig`, `CapturedImage` | `core`; `render` chỉ là `implementation` nên UI không thấy |
| `importer` | `ModelImporters` (chọn importer theo đuôi file), `ModelImporter`, `importer.obj`, `importer.gltf` (có cả `GltfModelExporter`) | `core`, gson, GraalJS + GraalWasm (giải nén Draco) |
| `ui` | Editor JavaFX: `EditorWindow`, `viewport/` (có Edit Mode), `panel/`, `nodes/` (node editor), `edit/` (undo), `widget/` | `engine`, `importer`, JavaFX |
| `app` | `Main`, `SimpleRenderApp`, `LaunchOptions` | `ui` |

`importer` chỉ thấy `core`, nên code đọc file không gọi được renderer hay UI.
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
     EditOverlayPass       cạnh, đỉnh và mặt đang chọn của mesh đang sửa (không có trong ảnh PNG xuất ra)
     read back             ─► host.onFrame(pixel BGRA, width, height, camera)
5. ngủ cho tới frame kế tiếp (mặc định 60 FPS)
```

Trong `ScenePass`, object đục (`OPAQUE`, `MASK`) được vẽ trước theo thứ tự trong scene. Object trong suốt (`BLEND`) vẽ sau,
sắp từ xa tới gần camera, không ghi depth, dùng alpha premultiplied để kính vẫn giữ được phản chiếu. Phần ánh sáng mà
kính phản chiếu thì không đi xuyên qua nó, nên rìa kính đục hơn ở giữa.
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

- Bề mặt phản chiếu ánh sáng theo Disney principled BRDF (`principled.glsl`, xem mục 8). `lighting.glsl` cộng ánh sáng
  trực tiếp của các đèn (tối đa 16), `environment.glsl` cộng ánh sáng gián tiếp, `pbr.frag` ghép lại thành màu của pixel.
- `intensity` của đèn là độ sáng mà một bề mặt trắng, nhám, quay thẳng về phía đèn hiển thị (trước tone mapping).
  SUN: độ sáng đó ở mọi nơi. POINT, SPOT: độ sáng đó ở khoảng cách 1 m, giảm theo 1/d², về 0 mượt tại `range`.
  AREA (hình chữ nhật trên mặt XZ cục bộ): nhìn từ xa thì như POINT; đèn càng lớn thì bóng càng mềm.
- Bóng: tất cả nằm trong một depth texture array 24 lớp. SUN dùng 4 cascade, SPOT và AREA dùng 1 lớp, POINT dùng 6.
  Hết lớp thì các đèn còn lại không có bóng (có log cảnh báo). Vật liệu `MASK` cắt lỗ trong bóng, `BLEND` không đổ bóng.
- Môi trường (`Environment`): `COLOR`, `SKY` (bầu trời tự sinh, có mặt trời và sương mù) hoặc `HDRI` (ảnh `.hdr`
  equirectangular). Nó vừa là nền vừa chiếu sáng gián tiếp (irradiance + specular cubemap), chỉ tính lại khi môi trường đổi.
  Mặt trời của `SKY` chỉ để nhìn: ánh sáng trực tiếp đến từ một đèn SUN (scene mặc định đặt đèn này đúng hướng mặt trời).

## 8. Vật liệu và texture

- `MaterialData` là các giá trị của Disney principled BRDF (Burley 2012). Mỗi giá trị được nhân với texture tương ứng nếu
  có, nên giá trị 1 (hoặc màu trắng) giữ nguyên texture.

  | Giá trị | Ý nghĩa | Ví dụ |
  | --- | --- | --- |
  | `metallic`, `roughness` | 0 = phi kim, 1 = kim loại; 0 = gương, 1 = nhám | nhựa, kim loại |
  | `specular`, `specularTint` | Phi kim phản chiếu bao nhiêu khi nhìn thẳng (0,5 = 4 %, 1 = 8 %); phản chiếu ngả theo màu nền bao nhiêu | vải (thấp), lụa (cao) |
  | `subsurface` | Ánh sáng lan dưới bề mặt, làm mềm chỗ chuyển sáng tối | sáp |
  | `anisotropic`, `anisotropicRotation` | Highlight kéo dài theo một hướng | thép xước, lụa |
  | `sheen`, `sheenColor`, `sheenRoughness` | Sợi nhỏ bắt sáng ở rìa | nhung, len |
  | `clearcoat`, `clearcoatRoughness` | Lớp trong suốt phủ ngoài; normal map không làm nó gồ ghề | sơn xe, gỗ sơn bóng, gốm |

- `principled.glsl` khác bài báo của Disney ở hai lớp ngoài, vốn làm theo glTF và Blender 4: sheen dùng công thức vi sợi
  "Charlie", vì sheen của bài báo quá yếu để thấy được trên nhung; clearcoat mạnh như sơn thật, không phải một phần tư.
  Lớp ngoài phản chiếu bao nhiêu thì các lớp trong nhận ít đi bấy nhiêu.
- Mỗi scene shader được biên dịch thành hai bản. Vật liệu có `subsurface`, `anisotropic`, `sheen` và `clearcoat` đều bằng
  0 (`MaterialBinder.isSimple`) dùng bản `SIMPLE_MATERIAL`, trong đó trình biên dịch GLSL bỏ hẳn phần tính bốn thứ này.
  Ví dụ Sponza với 5 đèn ở 1920 x 1080, trên GPU tích hợp, mất khoảng 33 ms mỗi frame với bản này, và 42–50 ms nếu mọi
  vật liệu cần bản đầy đủ.
- `MaterialPreset` là các vật liệu mẫu, chia nhóm PLASTIC, METAL, FABRIC, OTHER. Mẫu nào có hoa văn thì tự sinh texture,
  không cần file ảnh.
- Mỗi `TextureSlot` có UV set (0 hoặc 1), `UvTransform` (offset, tiling, góc xoay giống `KHR_texture_transform`) và kênh
  (R, G, B, A) cho các map một giá trị.
- `ProceduralTexture` sinh ảnh lặp liền mạch ngay trên CPU: NOISE, VORONOI, BRICK, CHECKER, WEAVE (vải dệt: `detail` là số
  sợi mà một sợi dọc đi qua phía trên trước khi luồn xuống, 1 = dệt trơn, 3 = denim). Dùng cho slot `NORMAL` thì độ sáng
  của hoa văn được coi là độ cao và được đổi thành normal map; riêng BRICK và WEAVE có hình khối thật của viên gạch, sợi vải.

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
  phải biên dịch (khoảng 30–50 ms, trên render thread). Ngoại lệ là số 0 ở Subsurface, Anisotropic, Sheen và Clearcoat của
  Principled BSDF: nó được ghi thẳng vào GLSL để bỏ phần tính tốn đó, nên kéo khỏi 0 thì biên dịch lại một lần. Shader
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

## 10. Đọc file model

`ModelImporters` giữ sẵn các importer và chọn theo đuôi file. File lỗi, kể cả khi thiếu thư viện, không làm sập app:
nó ghi log và ném `ModelImportException` có tên file kèm lý do, rồi editor hiện lý do đó trên thanh trạng thái.

| Importer | Đọc được |
| --- | --- |
| `importer.obj` | OBJ: nhiều object / group / `usemtl`, n-gon (kể cả đa giác lõm), chỉ số âm, tự sinh normal và UV khi thiếu; MTL: các giá trị Phong được đổi sang PBR, các giá trị PBR `Pr Pm Ps Pc Pcr aniso anisor`, các map kèm tuỳ chọn `-s -o -bm` |
| `importer.gltf` | glTF / GLB: cây node, accessor sparse, Draco, vật liệu PBR, `KHR_texture_transform`, `KHR_materials_` + `emissive_strength`, `unlit`, `ior`, `specular`, `sheen`, `clearcoat`, `anisotropy` |

Vật liệu glTF có texture riêng cho specular, sheen, clearcoat hay anisotropy thì được nạp thành vật liệu node.

Chưa hỗ trợ: animation, skinning, morph target. Về vật liệu glTF: transmission (kính trong suốt hiện thành đục), normal map
riêng của clearcoat, màu phản chiếu khác màu nền (chỉ giữ độ sáng của `specularColorFactor`, bỏ `specularColorTexture`),
và phi kim phản chiếu hơn 8 %.

### Ghi file GLB

`GltfModelExporter` ghi mesh, vật liệu và ảnh theo đúng glTF chuẩn (`GltfMaterialWriter` làm ngược lại
`GltfMaterialLoader`). Những gì glTF không có chỗ chứa nằm trong `extras` (`GltfExtras`): `Shape` của mesh, và toàn bộ
`MaterialData` kể cả node. Mỗi phần kèm một checksum của dữ liệu chuẩn đi cùng nó: phần mềm khác sửa dữ liệu mà vẫn giữ
`extras` thì checksum không khớp, và importer dùng dữ liệu chuẩn. Thêm một giá trị vào `MaterialData` thì nó tự được ghi;
file cũ không có giá trị đó sẽ nhận giá trị của `MaterialData.DEFAULT`.

File do editor ghi (nhận ra qua `asset.generator`) giữ nguyên vị trí khi mở; model khác được đặt đứng trên sàn.

## 11. Edit Mode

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
| `MeshOperations`, `Inset` | Các phép sửa: nhận mesh và vùng chọn, trả về mesh mới và vùng chọn mới (`Edited`) |
| `MeshSelection` | Những đỉnh, cạnh hoặc mặt đang chọn |
| `ElementPicker` | Tìm đỉnh, cạnh, mặt ở dưới chuột hoặc trong khung chọn |
| `EditOverlayPass` | Vẽ cạnh, đỉnh và mặt đang chọn |
| `ui/viewport/MeshEditor` | Trạng thái của Edit Mode: đang sửa object nào, chọn phần nào |
| `ui/viewport/Transformation` | Một lần G, R, S hoặc I đang diễn ra, trên cả object (`ObjectTarget`) hoặc trên một phần của mesh (`MeshTarget`) |

- **Undo:** mỗi bước sửa thay object bằng bản có `MeshData` mới, nên `Document` không cần biết gì về Edit Mode. `MeshEditor`
  đi theo `Document` và nhớ vùng chọn của từng `MeshData`, nhờ vậy undo trả lại cả vùng chọn. Mỗi bước giữ một mesh cũ,
  nên `Document` quên các bước cũ nhất khi chúng chiếm quá 512 MiB.
- **Chỉ chọn được thứ nhìn thấy:** `ElementPicker` tự vẽ vùng quanh chuột (hoặc khung chọn) thành một ảnh độ sâu nhỏ trên
  CPU, nên có kết quả ngay mà không phải chờ render thread. Vật liệu `BLEND` không che gì cả.
- **Overlay:** vẽ sau hậu kỳ để bloom, DOF hay tone mapping không làm đổi màu nó. Shader so khoảng cách với depth của
  scene để bỏ những gì bị che.
- **Tốc độ:** trong lúc rê chuột, mesh được tính lại nhiều nhất một lần cho mỗi frame hiện ra. Mỗi lần mất khoảng 3 ms với
  2.000 mặt và 40 ms với 89.000 mặt; giới hạn là `MeshEditor.MAX_TRIANGLES`.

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
  `ElementPicker` nhìn xuyên qua mọi thứ (`seeThrough`).
- **Phép sửa điểm** (`SplineOperations`) phải giữ cho mảng luôn là một lưới, nên chỉ thêm và bớt cả hàng hoặc cả cột.
  Phép sửa chỉ viết cho cột; với hàng thì mảng được xoay lại để hàng thành cột.

## 12. Mở rộng

- **Thêm scene shader:** tạo `shaders/<tên>.frag` (dùng chung `mesh.vert`, `#include "material.glsl"`), thêm tên vào
  `ShaderLibrary.SCENE_SHADERS`; nó tự xuất hiện trong ô chọn view mode của UI.
- **Thêm vật liệu mẫu:** thêm một hằng vào `MaterialPreset` và một nhánh trong `material()`; nó tự có trong menu *Preset*.
- **Thêm hoa văn tự sinh:** thêm một `ProceduralTexture.Kind` (trình biên dịch chỉ ra các `switch` còn thiếu), viết nó
  trong `ProceduralPattern`, rồi thêm tên vào `TextureEditor.Source`.
- **Thêm hiệu ứng hậu kỳ:** thêm field vào `PostProcessSettings` (và vào `copy()`, test sẽ báo nếu quên), xử lý trong
  `PostProcessPass` hoặc một pass mới, thêm control trong `ui/panel/RenderProperties`.
- **Thêm pass:** tạo class `XxxPass` trong `render` (có `render(...)` và `close()`), gọi nó trong `Renderer.render()`.
- **Thêm định dạng model:** tạo package mới trong `importer` (ví dụ `importer.fbx`), implement `ModelImporter`, rồi
  thêm nó vào danh sách trong `ModelImporters`.
- **Thêm loại node:** thêm một hằng vào `NodeType` (category, socket, setting, Javadoc ghi công thức), rồi viết GLSL cho
  nó trong class `render.nodes.<Category>Nodes` tương ứng (thiếu thì lúc sinh shader sẽ báo lỗi). Menu Shift + A tự
  có node mới.
- **Thêm phép sửa mesh:** viết nó trong `MeshOperations`, gọi nó từ `MeshEditor`, rồi thêm phím trong `Viewport.editKey`
  và nút trong `EditBar`. Phép nào cần rê chuột để chọn độ lớn (như bevel) thì là một `Transformation.Kind` mới.
- **Thêm kiểu nội suy:** thêm một hằng vào `Interpolation` và một nhánh tính trọng số trong `weights()`; nó tự có trong ô
  *Interpolation*, cho cả đường cong lẫn mảng.
- **Thêm loại object:** thêm một record vào `ObjectContent` (sealed), xử lý nó trong `Scene.snapshot()`, renderer và
  bảng thuộc tính; trình biên dịch chỉ ra mọi `switch` còn thiếu.

## 13. Kiểm thử

- `./gradlew test`: một số test nhỏ cho phần dễ sai: phép tính ma trận và góc xoay, picking, undo, mô phỏng hạt, các
  phép sửa mesh, nội suy đường cong và mảng, đọc file `.hdr`, importer OBJ và glTF, ghi GLB rồi đọc lại, graph node và việc sửa graph trong
  editor. Ngoài ra có vài test render thật (dùng `TestRenderer`), lưu ảnh vào `render/build/renders/`;
  `NodeMaterialsTest` kiểm tra vật liệu sau *Use Nodes* cho ảnh giống vật liệu thường (sai khác trung bình dưới 1/255);
  `MaterialPresetsTest` vẽ mọi vật liệu mẫu (`material-presets.png`) và kiểm tra rằng trong một căn phòng trắng không
  mẫu nào sáng hơn tường, tức là không phản chiếu nhiều hơn ánh sáng nhận được.
- Smoke test app thật: `./gradlew run --args="--model test.obj --max-frames 300"` sẽ tự thoát sau 300 frame;
  `--export out.png` lưu ảnh để xem.
