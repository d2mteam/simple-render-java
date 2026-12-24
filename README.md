# Simple Render (Java)

Engine render 3D và editor nhỏ kiểu Blender, viết bằng Java 21, LWJGL (OpenGL 3.3) và JavaFX.
Mục tiêu của project: **đơn giản, dễ đọc, kiến trúc rõ ràng**.

- **Vật liệu:** theo Disney principled PBR (metallic, roughness, specular, subsurface, anisotropic, sheen, clearcoat). Có
  sẵn 23 mẫu: nhựa, cao su, các kim loại, vải (cotton, lanh, denim, len, nhung, lụa), da, gốm, sơn xe, gỗ sơn, kính, sáp.
- **Ánh sáng:** đèn sun, point, spot, area đều có bóng đổ; môi trường là màu trơn, bầu trời tự sinh hoặc ảnh HDRI.
- **Texture:** map màu, metallic, roughness, normal, AO, emissive, alpha; mỗi map chỉnh được tiling, offset, góc xoay UV;
  texture tự sinh (noise, voronoi, gạch, caro, vải dệt).
- **Node vật liệu:** node editor giống Shader Editor của Blender: kéo dây giữa các socket, Shift + A để thêm node, thả
  file ảnh vào để tạo node Image Texture. Mỗi vật liệu dùng node được sinh thành một shader GLSL riêng (giống EEVEE).
- **Sửa hình khối (Edit Mode):** chọn đỉnh, cạnh, mặt rồi di chuyển, xoay, co giãn, extrude, inset, lấp lỗ, xoá.
- **Đường cong và mảng mặt cong:** chỉ cần đặt vài điểm điều khiển, phần ở giữa được nội suy (tuyến tính, Catmull-Rom,
  B-spline hoặc Bézier).
- **Hạt:** nguồn phát là một object trong scene; chỉnh tốc độ phát, tuổi thọ, trọng lực, gió, màu và kích thước theo tuổi;
  va chạm sàn; có mẫu lửa, khói, tia lửa, tuyết.
- **Hậu kỳ:** HDR, tone mapping (ACES, AgX, Reinhard), bloom, SSAO, FXAA, depth of field, motion blur.
- **Editor:** danh sách object, bảng thuộc tính, click để chọn, phím G / R / S, undo / redo, xuất PNG.
- **Nạp model** OBJ + MTL và glTF / GLB (có Draco); **xuất model** ra GLB, mở lại thì sửa tiếp được.

## Module

```
app ──► ui ──► engine ──► render ──► core
         └───► importer ─────────────┘
```

| Module | Việc duy nhất |
| --- | --- |
| `core` | Dữ liệu: mesh, đường cong và các phép sửa chúng, vật liệu, texture, đèn, hạt, scene. Không OpenGL, không JavaFX |
| `render` | Vẽ một `SceneSnapshot` bằng OpenGL |
| `engine` | Giữ render thread; là phần render duy nhất UI được gọi |
| `importer` | Đọc file model (OBJ + MTL, glTF / GLB) thành mesh và vật liệu của `core`, và ghi chúng ra GLB |
| `ui` | Editor JavaFX |
| `app` | Hàm `main`: mở engine và editor |

Mỗi module chỉ thấy những module nó khai báo trong `build.gradle`, nên import sai chiều (ví dụ `ui` gọi thẳng `render`,
hay `importer` gọi `engine`) thì Gradle báo lỗi biên dịch ngay.

## Chạy

```bash
./gradlew run                                    # mở editor với scene mặc định
./gradlew run --args="--model test.obj"
./gradlew run --args="--model scene.glb --export out.png"
./gradlew test
```

| Tham số | Ý nghĩa |
| --- | --- |
| `--model <file>` | Model nạp lúc khởi động (`.obj`, `.gltf`, `.glb`) |
| `--shader <name>` | `pbr` (mặc định) hoặc `debug_mesh` (tô màu theo normal) |
| `--max-frames <n>` | Tự thoát sau n frame (dùng cho smoke test) |
| `--export <file.png>` | Render scene khởi động ở 1920 x 1080 sau `--max-frames` frame (mặc định 120), lưu PNG rồi thoát |

Cần JDK 21. Gradle tự tìm JDK đã cài (JAVA_HOME, `/usr/lib/jvm`, `~/.jdks` của IntelliJ, SDKMAN, ...).

## Điều khiển trong editor

| Thao tác | Phím / chuột |
| --- | --- |
| Chọn object | Click trái; Shift + click để chọn thêm; click chỗ trống để bỏ chọn |
| Di chuyển / xoay / co giãn | **G** / **R** / **S**, rê chuột; **X Y Z** khoá theo trục; gõ số để nhập giá trị; click trái hoặc Enter để xác nhận, click phải hoặc Esc để huỷ |
| Nhân bản / xoá | Shift + D / Del hoặc X |
| Undo / redo | Ctrl + Z / Ctrl + Shift + Z hoặc Ctrl + Y |
| Nhìn quanh và bay | Giữ chuột phải, rê chuột; trong lúc giữ: **W A S D** để đi, **E / Q** để lên / xuống |
| Tiến / lùi | Lăn chuột |
| Xoay quanh / kéo ngang | Kéo chuột giữa / Shift + kéo chuột giữa |
| Nhìn vào vùng chọn | **F** |
| Sửa hình của mesh đang chọn | **Tab** (xem [Edit Mode](#edit-mode)) |

Thêm object bằng menu **Add** (hình cơ bản, đường cong, mảng mặt cong, đèn, nguồn hạt); thuộc tính nằm ở các tab
*Object*, *World*, *Render* bên phải.

Để dùng vật liệu mẫu: chọn một mesh, rồi ở tab *Object*, dòng *Preset*, bấm **Choose…** và chọn trong nhóm *Plastic*,
*Metal*, *Fabric* hay *Other*. Mẫu thay toàn bộ vật liệu cũ (Ctrl + Z để lấy lại); sau đó mọi giá trị và texture đều chỉnh
tiếp được.

### Edit Mode

Chọn một mesh rồi bấm **Tab** (hoặc nút **Edit Mode** trên thanh công cụ) để sửa hình của nó; bấm **Tab** lần nữa để
thoát. Các cạnh của mesh hiện ra, phần đang chọn có màu cam. Chỉ chọn được những gì nhìn thấy; muốn chọn phía sau thì
xoay camera ra đó.

| Thao tác | Phím / chuột |
| --- | --- |
| Chọn theo đỉnh / cạnh / mặt | **1** / **2** / **3** |
| Chọn | Click trái; Shift + click để chọn thêm / bỏ chọn; kéo để chọn theo khung (Shift: chọn thêm, Ctrl: bỏ bớt); **A** chọn hoặc bỏ chọn tất cả |
| Di chuyển / xoay / co giãn | **G** / **R** / **S**, giống như với object |
| Extrude: kéo mặt hoặc cạnh ra khỏi khối | **E**; mặt đi theo hướng nó nhìn về, bấm **X Y Z** để đổi hướng. Ctrl + click: extrude thẳng tới chỗ chuột |
| Inset: tạo mặt nhỏ hơn bên trong mặt đang chọn | **I**, rê chuột về phía giữa |
| Fill: lấp lỗ, nối các đỉnh thành mặt, hoặc gộp các mặt thành một | **F** |
| Xoá phần đang chọn | **X** hoặc Del |
| Tô bóng mịn / phẳng | Nút **Smooth** / **Flat** ở góc khung nhìn |
| Xoay quanh phần đang chọn | Kéo chuột giữa |

Ví dụ, để làm một cái cốc từ scene mặc định: click khối *Cube* rồi bấm **X** để xoá nó, **Add → Mesh → Cylinder**, bấm
**Tab** rồi **3**, click mặt trên; **I**, gõ `0.1`, Enter để tạo thành cốc; **E**, gõ `-0.8`, Enter để khoét lòng cốc.

Giới hạn hiện tại:

- Hình đã sửa chỉ được giữ lại khi xuất ra file (xem [Lưu và mở lại model](#lưu-và-mở-lại-model)); đóng editor thì không
  được hỏi lưu.
- Model đọc từ file chỉ gồm tam giác, nên mỗi mặt chọn được là một tam giác (chọn nhiều mặt rồi bấm **F** để gộp). Mesh
  trên 200.000 tam giác thì không sửa được.
- Mặt mới có UV tự động, chiếu thẳng từ hướng mặt đó nhìn về; chưa sửa UV bằng tay được.
- Chưa có bevel, loop cut, subdivision và mirror.

### Đường cong và mảng mặt cong

**Add → Curve** tạo một cái ống chạy theo đường cong (*Curve*, *Circle*); **Add → Patch** tạo một tấm mặt cong (*Patch*,
*Vase*). Hình của chúng do vài điểm điều khiển quyết định, phần ở giữa các điểm được nội suy. Bấm **Tab** để sửa các
điểm; điểm nằm khuất phía sau hay bên trong vẫn hiện và chọn được.

| Thao tác | Phím / chuột |
| --- | --- |
| Chọn, di chuyển, xoay, co giãn các điểm | Giống như trong Edit Mode |
| Vẽ tiếp đường cong | Chọn điểm đầu hoặc điểm cuối, rồi Ctrl + click vào từng chỗ muốn đặt điểm mới (hoặc **E** rồi rê chuột) |
| Nới rộng mảng | Chọn điểm nằm trên một cạnh của mảng rồi bấm **E**: thêm cả một hàng hoặc một cột điểm |
| Thêm điểm vào giữa | Chọn các điểm liền nhau rồi bấm nút **Subdivide** |
| Nối hai đầu đường cong / mở ra lại | **F** hoặc nút **Close**; với mảng thì dùng ô *Closed U* / *Closed V* ở tab *Object* |
| Xoá điểm | **X** hoặc Del; với mảng phải chọn cả hàng hoặc cả cột |

Tâm đáy của *Vase* là tám điểm nằm cùng một chỗ: kéo khung để chọn cả tám trước khi di chuyển.

Mục *Curve or patch* ở tab *Object* có các giá trị còn lại. *Interpolation* là cách nội suy:

| Interpolation | Đường hoặc mặt đi thế nào |
| --- | --- |
| Linear | Thẳng từ điểm này tới điểm kia |
| Catmull-Rom (mặc định) | Mềm và đi qua mọi điểm; giữa hai điểm có thể phồng ra một chút |
| B-spline | Đều hơn, không phồng ra, nhưng chỉ đi gần các điểm (trừ hai đầu) |
| Bezier | Một đường Bézier chung cho tất cả các điểm, nên mỗi điểm kéo theo cả đường |

*Resolution* là số đoạn giữa hai điểm (càng lớn càng mịn), *Radius* là bán kính của ống. Nút **Convert to mesh** đổi
hình hiện tại thành mesh thường, để sửa tiếp từng mặt trong Edit Mode; sau đó không còn điểm điều khiển nữa (Ctrl + Z để
lấy lại).

Giới hạn hiện tại: chưa có tay nắm (handle) riêng cho từng điểm như Bézier của Blender, ống có cùng một bán kính suốt
chiều dài, và mỗi hình có nhiều nhất khoảng 100.000 mặt (nhiều hơn thì Resolution tự giảm).

### Lưu và mở lại model

Nút **Export model…** ghi các mesh đang chọn ra một file `.glb`; không chọn gì thì ghi mọi mesh đang hiện, kể cả sàn. Mở
lại bằng **Open model…**: mọi thứ ở đúng chỗ cũ, mesh vẫn còn các mặt nhiều cạnh, đường cong vẫn còn điểm điều khiển, vật
liệu vẫn còn node.

Blender và các phần mềm khác cũng mở được file này, nhưng chỉ thấy những gì glTF có: tam giác và vật liệu thường. Chúng
không thấy node (thay vào đó là các giá trị của vật liệu lúc tắt *Use Nodes*) và subsurface. Khi một map phải gộp với map
khác (alpha vào base colour, metallic với roughness) mà hai map có tiling khác nhau, map gộp dùng tiling của map đầu.

Nếu phần mềm khác đã sửa mesh hoặc vật liệu rồi lưu lại, editor lấy bản đã sửa đó, nên không còn điểm điều khiển hay node
của phần bị sửa. File không chứa đèn, nguồn hạt, môi trường và các giá trị ở tab *Render*.

### Node editor

Nút **Nodes** trên thanh công cụ mở node editor bên dưới viewport; nó hiện vật liệu của mesh đang chọn. Bấm **Use Nodes**
(trong node editor hoặc ở tab *Object*) để đổi vật liệu thành một node Principled BSDF kèm các node Image Texture; nhìn
vẫn y như trước. Trong lúc dùng node, bảng thuộc tính chỉ còn alpha mode, alpha cutoff và double-sided. Bỏ chọn
**Use Nodes** thì vật liệu quay về các giá trị cũ (Ctrl + Z lấy lại node).

Khi chuột nằm trên node editor, phím tắt là của node editor (X xoá node chứ không xoá object):

| Thao tác | Phím / chuột |
| --- | --- |
| Chọn node | Click trái; Shift + click để chọn thêm / bỏ chọn; kéo trên chỗ trống để chọn theo khung; **A** chọn tất cả |
| Di chuyển node | Kéo bằng chuột trái, hoặc **G** rồi rê chuột: click trái hoặc Enter để đặt, click phải hoặc Esc để huỷ |
| Nối dây | Kéo từ socket ra (bên phải) tới socket vào (bên trái); kéo đầu dây đang cắm ở socket vào để chuyển hoặc rút dây |
| Cắt dây | Ctrl + kéo chuột phải cắt ngang dây |
| Thêm node | Shift + A, hoặc click phải vào chỗ trống |
| Nhân bản / xoá | Shift + D / X hoặc Del |
| Kéo ngang / zoom | Kéo chuột giữa / lăn chuột |
| Nhìn toàn bộ | Home |
| Thêm ảnh | Thả file ảnh từ trình quản lý file vào node editor |

Chi tiết về luồng render, thread và cách mở rộng: [docs/RENDER_ARCHITECTURE.md](docs/RENDER_ARCHITECTURE.md).
