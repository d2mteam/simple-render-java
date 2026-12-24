# Simple Render (Java)

Engine render 3D và editor nhỏ kiểu Blender, viết bằng Java 21, LWJGL (OpenGL 3.3) và JavaFX.
Mục tiêu của project: **đơn giản, dễ đọc, kiến trúc rõ ràng**.

- **Vật liệu:** theo Disney principled PBR (metallic, roughness, specular, subsurface, anisotropic, sheen, clearcoat,
  transmission). Có sẵn 26 mẫu: nhựa, cao su, các kim loại, vải (cotton, lanh, denim, len, nhung, lụa), da, gốm, sơn xe,
  gỗ sơn, kính, nước, kim cương, sáp.
- **Kính thật:** ánh sáng đi xuyên qua bị khúc xạ, nên quả cầu thuỷ tinh lật ngược cảnh phía sau nó.
- **Ánh sáng:** đèn sun, point, spot, area đều có bóng đổ; môi trường là màu trơn, bầu trời tự sinh hoặc ảnh HDRI.
- **Texture:** map màu, metallic, roughness, normal, AO, emissive, alpha; mỗi map chỉnh được tiling, offset, góc xoay UV;
  texture tự sinh (noise, voronoi, gạch, caro, vải dệt).
- **Node vật liệu:** node editor giống Shader Editor của Blender: kéo dây giữa các socket, Shift + A để thêm node, thả
  file ảnh vào để tạo node Image Texture. Mỗi vật liệu dùng node được sinh thành một shader GLSL riêng (giống EEVEE).
- **Sửa hình khối (Edit Mode):** chọn đỉnh, cạnh, mặt rồi di chuyển, xoay, co giãn, extrude, inset, bevel, loop cut,
  chia nhỏ, gộp, nhân bản, lấp lỗ, xoá; modifier *Mirror* và *Subdivision* giữ khối gốc để sửa tiếp.
- **Đường cong và mảng mặt cong:** chỉ cần đặt vài điểm điều khiển, phần ở giữa được nội suy (tuyến tính, Catmull-Rom,
  B-spline hoặc Bézier).
- **Hạt:** nguồn phát là một object trong scene; chỉnh tốc độ phát, tuổi thọ, trọng lực, gió, màu và kích thước theo tuổi;
  va chạm sàn; có mẫu lửa, khói, tia lửa, tuyết.
- **Xương (rigging):** tự dựng bộ xương, gắn mesh vào rồi xoay xương để tạo dáng; xương nào kéo đỉnh nào được tính tự
  động như *automatic weights* của Blender.
- **Hoạt hình:** chạy animation của file glTF (xương, morph target, chuyển động của node) với thanh thời gian để tua.
- **Hậu kỳ:** HDR, tone mapping (ACES, AgX, Reinhard), bloom, SSAO, FXAA, depth of field, motion blur.
- **Xuất ảnh** PNG tới gấp đôi 4K, vẽ như trong viewport hoặc bằng path tracing (bóng đổ, phản chiếu, khúc xạ và ánh sáng
  gián tiếp đều đúng).
- **Editor:** object xếp thành cây cha – con, bảng thuộc tính, click để chọn, undo / redo. Di chuyển, xoay, co giãn bằng
  tay cầm quanh vùng chọn (gizmo) hoặc bằng phím G / R / S.
- **Chế độ xem** như *viewport shading* của Blender: khung dây, khối trơn không texture, vật liệu dưới ánh sáng studio,
  ảnh hoàn chỉnh, và màu theo normal.
- **File dự án** (`.srp`): lưu toàn bộ scene để mở lại và làm tiếp. Đóng editor khi chưa lưu thì được hỏi; chương trình
  bị tắt đột ngột thì lần mở sau lấy lại được phần chưa lưu.
- **Nạp model** OBJ + MTL và glTF / GLB (có Draco); **xuất model** ra GLB, mở lại thì sửa tiếp được.

## Module

```
app ──► ui ──► engine ──► render ──► core
         │        └─────► trace ─────┤
         └───► importer ─────────────┘
```

| Module | Việc duy nhất |
| --- | --- |
| `core` | Dữ liệu: mesh, đường cong, bộ xương và các phép sửa chúng, vật liệu, texture, animation, đèn, hạt, scene. Không OpenGL, không JavaFX |
| `render` | Vẽ một `SceneSnapshot` bằng OpenGL |
| `trace` | Vẽ một `SceneSnapshot` bằng path tracing trên CPU, cho ảnh xuất ra |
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
./gradlew run --args="--project scene.srp --export out.png --samples 64"   # path tracing
./gradlew test
```

| Tham số | Ý nghĩa |
| --- | --- |
| `--project <file.srp>` | Dự án mở lúc khởi động |
| `--model <file>` | Model nạp lúc khởi động (`.obj`, `.gltf`, `.glb`) |
| `--clip <tên hoặc số>` | Đi với `--model`: clip animation được chạy, thay cho clip đầu tiên (số đếm từ 1) |
| `--time <giây>` | Thời điểm bắt đầu của animation; đi với `--export` thì ảnh chụp đúng lúc đó |
| `--view <tên>` | [Chế độ xem](#chế-độ-xem) lúc đầu: `wireframe`, `solid`, `material`, `rendered` (mặc định) hoặc `normals` |
| `--max-frames <n>` | Tự thoát sau n frame (dùng cho smoke test) |
| `--export <file.png>` | Render scene khởi động ở 1920 x 1080 sau `--max-frames` frame (mặc định 120), lưu PNG rồi thoát |
| `--samples <n>` | Đi với `--export`: vẽ ảnh bằng path tracing, n tia cho mỗi pixel |

Cần JDK 21. Gradle tự tìm JDK đã cài (JAVA_HOME, `/usr/lib/jvm`, `~/.jdks` của IntelliJ, SDKMAN, ...).

### Giới hạn RAM

Để máy không bị đơ, editor giữ tối đa 2 GB dữ liệu (heap của Java), và undo quên các bước cũ nhất khi chúng chiếm quá một
phần tư mức đó. Ảnh xuất ra có tối đa 16,7 triệu pixel, gấp đôi 4K. Path tracing luôn chừa lại một hoặc hai luồng CPU. Khi
build, Gradle làm tối đa 4 việc cùng lúc và tự tắt sau 15 phút không dùng.

Nếu một model rất lớn báo thiếu bộ nhớ thì nâng mức đó lên: `./gradlew run -Pheap=4g`.

## Điều khiển trong editor

| Thao tác | Phím / chuột |
| --- | --- |
| Chọn object | Click trái; Shift + click để chọn thêm; click chỗ trống để bỏ chọn |
| Di chuyển / xoay / co giãn | Kéo [tay cầm](#tay-cầm-và-quả-cầu-trục) quanh vùng chọn; hoặc **G** / **R** / **S**, rê chuột; **X Y Z** khoá theo trục; gõ số để nhập giá trị; click trái hoặc Enter để xác nhận, click phải hoặc Esc để huỷ |
| Nhân bản / xoá | Shift + D / Del hoặc X |
| Undo / redo | Ctrl + Z / Ctrl + Shift + Z hoặc Ctrl + Y |
| Chạy / dừng animation | Space (xem [Animation](#animation)) |
| Dự án mới / mở / lưu / lưu thành file khác | Ctrl + N / Ctrl + O / Ctrl + S / Ctrl + Shift + S (xem [Lưu dự án](#lưu-dự-án)) |
| Nhìn quanh và bay | Giữ chuột phải, rê chuột; trong lúc giữ: **W A S D** để đi, **E / Q** để lên / xuống |
| Tiến / lùi | Lăn chuột |
| Xoay quanh / kéo ngang | Kéo chuột giữa / Shift + kéo chuột giữa; hoặc làm vậy bằng chuột trái trên quả cầu trục |
| Nhìn vào vùng chọn | **F** |
| Nhìn thẳng theo một trục | Click vào đầu trục đó trên quả cầu trục |
| Đổi chế độ xem | **Z**, hoặc hàng nút ở góc khung nhìn (xem [Chế độ xem](#chế-độ-xem)) |
| Sửa hình của mesh, hoặc dựng bộ xương đang chọn | **Tab** (xem [Edit Mode](#edit-mode) và [Xương](#xương-dựng-và-tạo-dáng)) |
| Tạo dáng cho bộ xương | Ctrl + Tab |

Thêm object bằng menu **Add** (hình cơ bản, đường cong, mảng mặt cong, đèn, nguồn hạt, bộ xương, object rỗng); thuộc tính
nằm ở các tab *Object*, *World*, *Render* bên phải.

Để dùng vật liệu mẫu: chọn một mesh, rồi ở tab *Object*, dòng *Preset*, bấm **Choose…** và chọn trong nhóm *Plastic*,
*Metal*, *Fabric* hay *Other*. Mẫu thay toàn bộ vật liệu cũ (Ctrl + Z để lấy lại); sau đó mọi giá trị và texture đều chỉnh
tiếp được.

### Tay cầm và quả cầu trục

Quanh vùng chọn luôn có tay cầm để kéo bằng chuột trái: cho object, cho đỉnh, cạnh, mặt trong Edit Mode, và cho xương.
Đỏ là trục X, xanh lá là Y, xanh dương là Z.

| Tay cầm | Kéo để |
| --- | --- |
| Vòng màu / vòng trắng bên ngoài | Xoay quanh trục đó / xoay quanh hướng nhìn |
| Mũi tên / vòng tròn nhỏ ở giữa | Di chuyển theo trục đó / di chuyển tự do |
| Hộp vuông | Co giãn theo trục đó. Muốn co giãn đều thì bấm **S**, hoặc tắt *Rotate* rồi kéo vòng trắng |

Thả chuột để xác nhận, Esc hoặc click phải để huỷ; trong lúc kéo vẫn gõ số và đổi trục bằng **X Y Z** được. Dòng
*Handles* ở góc khung nhìn bật tắt từng loại. Tay cầm không cản việc chọn: click mà không kéo thì chọn thứ nằm sau nó,
và khi giữ Shift, Ctrl hoặc Alt thì tay cầm coi như không có.

Quả cầu trục ở góc trên bên phải khung nhìn cho biết đang nhìn từ phía nào. Kéo nó để xoay quanh vùng chọn (tiện khi
dùng touchpad, không có chuột giữa), click vào một đầu trục để nhìn thẳng từ phía đó, click lần nữa để nhìn từ phía đối
diện.

### Chế độ xem

Đổi bằng hàng nút ở góc trên bên phải khung nhìn, hoặc bấm **Z** để mở menu ngay tại chuột.

| Chế độ | Để xem gì |
| --- | --- |
| *Wireframe* | Chỉ có cạnh, kể cả cạnh ở phía sau. Trong Edit Mode thì chọn được cả đỉnh và cạnh ở phía sau |
| *Solid* | Hình khối màu xám, không có vật liệu và texture. Đèn đi theo camera nên nhìn từ đâu cũng rõ |
| *Material* | Vật liệu và texture dưới ánh sáng studio có sẵn, dù scene có đèn hay không |
| *Rendered* | Ảnh hoàn chỉnh với đèn, môi trường và hiệu ứng của scene |
| *Normals* | Bề mặt quay về hướng nào, hiện bằng màu; để kiểm tra normal map và chỗ tô bóng mịn hay phẳng |

### Cây object

Các object ở góc trên bên phải xếp thành cây, như Outliner của Blender. Object con đi theo object cha: di chuyển, xoay,
co giãn, ẩn, nhân bản hay xoá object cha thì cả nhánh bên dưới cũng vậy. Vị trí, góc xoay và scale của object con ở tab
*Object* là so với object cha.

| Thao tác | Phím / chuột |
| --- | --- |
| Cho các object đang chọn thuộc về một object khác | Kéo chúng thả lên object đó; hoặc chọn chúng trước, Shift + click object cha sau cùng, rồi Ctrl + **P** |
| Gỡ ra | Thả xuống dưới dòng cuối của cây, hoặc Alt + **P** |
| Gộp các object đang chọn thành một nhóm | Ctrl + **G** |
| Chọn object cha / các object con | **[** / **]** |
| Đổi tên / ẩn, hiện | Double click vào tên / click vào con mắt |

Click phải trong cây cũng có các lệnh trên. Đổi cha thì object vẫn đứng yên tại chỗ. Nhóm là một object rỗng (*Empty*)
đặt ở giữa những gì nó chứa. File glTF mở ra giữ nguyên cây của nó.

Có hai điểm khác Blender: ẩn hoặc xoá object cha thì các con cũng bị ẩn hoặc xoá theo (muốn giữ chúng thì Alt + P trước),
và chưa có Collection.

### Kính, nước, kim cương

Hai giá trị *Transmission* và *IOR* ở mục *Material* biến một vật liệu thành trong suốt. *Transmission* là phần ánh sáng
đi xuyên qua (1 = trong hẳn), *IOR* là chiết suất: nước 1,33, thuỷ tinh 1,5, kim cương 2,42. Màu nền nhuộm màu những gì
nhìn thấy qua nó, còn *Roughness* làm nó mờ như kính nhám. Trong node editor, dùng node *Glass BSDF* hoặc hai socket cùng
tên của *Principled BSDF*.

Mesh kín (khối cầu, khối hộp) bẻ cong ánh sáng như một khối đặc; mesh hở (tấm phẳng, cái bình) được coi là một lớp mỏng
nên không bẻ cong gì.

Trong viewport, kính chỉ thấy được những gì có trong khung hình, nên hình khúc xạ là gần đúng: chỗ bị vật khác che thì
được đoán mờ, và mép vật ở phía sau có thể bị răng cưa. Kính không đổ bóng, và hạt nằm sau kính thì không thấy được.

### Lưu dự án

Menu **File** ở đầu thanh công cụ có *New*, *Open…*, *Save* và *Save as…*. File dự án có đuôi `.srp` và chứa mọi thứ
trong editor: các object (kể cả object đang ẩn), hình khối và đường cong còn sửa được, vật liệu và node, đèn, nguồn hạt,
môi trường (cả ảnh HDRI), camera, và các giá trị ở tab *Render*. Không lưu vùng đang chọn, view mode và lịch sử undo.

Tên file nằm trên tiêu đề cửa sổ, có thêm dấu `*` khi còn thay đổi chưa lưu. Lúc đó, nếu bạn đóng editor, tạo dự án mới
hay mở dự án khác thì editor hỏi lưu trước.

**Tự động lưu:** trong lúc còn thay đổi chưa lưu, cứ hai phút editor ghi một bản sao vào thư mục
`~/.local/state/simple-render/autosave`; file dự án của bạn không bị đụng tới. Nếu chương trình bị tắt đột ngột, lần
mở sau nó hỏi có lấy lại bản đó không: *Restore* là lấy lại (nhớ bấm lưu sau đó), *Discard* là bỏ đi, *Decide later* là
để lần sau hỏi tiếp. Lưu dự án hoặc thoát như bình thường thì bản sao tự được xoá.

File `.srp` thật ra là một file GLB: đổi đuôi thành `.glb` thì Blender và các phần mềm khác mở được, nhưng chỉ thấy các
mesh đang hiện (xem [Xuất và mở lại model](#xuất-và-mở-lại-model)).

### Edit Mode

Chọn một mesh rồi bấm **Tab** (hoặc nút **Edit Mode** trên thanh công cụ) để sửa hình của nó; bấm **Tab** lần nữa để
thoát. Các cạnh của mesh hiện ra, phần đang chọn có màu cam. Chỉ chọn được những gì nhìn thấy; muốn chọn phía sau thì
xoay camera ra đó, hoặc bấm **Z** và chọn *Wireframe*.

| Thao tác | Phím / chuột |
| --- | --- |
| Chọn theo đỉnh / cạnh / mặt | **1** / **2** / **3** |
| Chọn | Click trái; Shift + click để chọn thêm / bỏ chọn; kéo để chọn theo khung (Shift: chọn thêm, Ctrl: bỏ bớt); **A** chọn hoặc bỏ chọn tất cả |
| Di chuyển / xoay / co giãn | Tay cầm, hoặc **G** / **R** / **S**, giống như với object |
| Extrude: kéo mặt hoặc cạnh ra khỏi khối | **E**; mặt đi theo hướng nó nhìn về, bấm **X Y Z** để đổi hướng. Ctrl + click: extrude thẳng tới chỗ chuột |
| Inset: tạo mặt nhỏ hơn bên trong mặt đang chọn | **I**, rê chuột về phía giữa |
| Bevel: vát hoặc bo tròn các cạnh đang chọn (hoặc các cạnh của mặt đang chọn) | Ctrl + **B**, rê chuột ra xa để vát rộng hơn; lăn chuột để chọn số đoạn (1 = vát phẳng, nhiều hơn = tròn hơn) |
| Loop cut: cắt thêm cạnh vòng quanh một dải mặt bốn cạnh | Để chuột trên một cạnh rồi bấm Ctrl + **R**; rê chuột dọc theo cạnh để dời chỗ cắt, lăn chuột để chọn số vết cắt |
| Subdivide: chia mỗi mặt đang chọn thành các mặt bốn cạnh quanh một đỉnh mới ở giữa | Nút **Subdivide** |
| Merge: gộp các đỉnh đang chọn thành một đỉnh ở giữa | **M** |
| Nhân bản các mặt đang chọn | Shift + **D** rồi rê chuột |
| Fill: lấp lỗ, nối các đỉnh thành mặt, hoặc gộp các mặt thành một | **F** |
| Xoá phần đang chọn | **X** hoặc Del |
| Chọn cả vòng cạnh, hoặc cả dải mặt | Alt + click hoặc double click vào một cạnh (thêm Shift để chọn thêm) |
| Chọn cả khối liền nhau ở dưới chuột | **L** |
| Tô bóng mịn / phẳng | Nút **Smooth** / **Flat** ở góc khung nhìn |
| Xoay quanh phần đang chọn | Kéo chuột giữa |

Loop cut, bevel và các phím tắt khác đều có nút ở góc khung nhìn; nút **Loop cut** cắt từ cạnh đang chọn. Trong lúc rê
chuột, gõ số để nhập giá trị: bề rộng tính bằng mét với bevel, vị trí từ -1 tới 1 với loop cut.

Ví dụ, để làm một cái cốc từ scene mặc định: click khối *Cube* rồi bấm **X** để xoá nó, **Add → Mesh → Cylinder**, bấm
**Tab** rồi **3**, click mặt trên; **I**, gõ `0.1`, Enter để tạo thành cốc; **E**, gõ `-0.8`, Enter để khoét lòng cốc.

Giới hạn hiện tại:

- Model đọc từ file chỉ gồm tam giác, nên mỗi mặt chọn được là một tam giác (chọn nhiều mặt rồi bấm **F** để gộp). Mesh
  trên 200.000 tam giác thì không sửa được.
- Mặt mới có UV tự động, chiếu thẳng từ hướng mặt đó nhìn về; chưa sửa UV bằng tay được.
- Bevel dừng lại khi có một cạnh sắp biến mất, nhưng không nhận ra khi các mặt đè lên nhau; nó bỏ qua những cạnh không
  nằm giữa đúng hai mặt.

### Mirror và Subdivision

Mục *Modifiers* ở tab *Object* đổi hình của mesh mà vẫn giữ khối gốc để sửa tiếp, giống modifier của Blender:

| Modifier | Việc |
| --- | --- |
| *Mirror X*, *Mirror Y*, *Mirror Z* | Phản chiếu mesh qua mặt phẳng đi qua gốc của object, vuông góc với trục đó. Nếu mesh nằm ở cả hai phía thì phần ở phía âm bị cắt bỏ. Tắt đi thì phần phản chiếu ở lại, thành hình thật |
| *Subdivision* (0 đến 4) | Chia nhỏ và làm tròn mesh (Catmull-Clark); mỗi mức có số mặt gấp bốn mức trước |

Trong Edit Mode, bạn sửa khối gốc, còn phần phản chiếu và bề mặt tròn tự chạy theo. Đỉnh nằm trên mặt phẳng phản chiếu
luôn ở lại trên đó, và các đỉnh khác không vượt qua được, nên hai nửa luôn khít nhau. Nút **Convert to mesh** đổi kết quả
thành mesh thường.

Mesh có Subdivision luôn được tô bóng mịn, và có nhiều nhất khoảng 200.000 mặt (nhiều hơn thì mức tự giảm).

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

### Xương: dựng và tạo dáng

Bộ xương (*armature*) là một object gồm nhiều xương. Mesh nào thuộc về nó trong [cây object](#cây-object) thì uốn theo
các xương. Để tạo dáng cho một nhân vật:

1. **Add → Armature → Human** cho một khung người 19 xương; hoặc *Single bone* cho một xương, rồi tự dựng tiếp từ đó.
2. Bấm **Tab** và đưa các khớp vào đúng chỗ bên trong mesh. Xương luôn được vẽ đè lên mesh nên lúc nào cũng thấy.
3. Bấm **Tab** để thoát. Chọn mesh, Shift + click bộ xương, rồi Ctrl + **P** (hoặc kéo mesh thả lên bộ xương trong cây).
4. Bấm Ctrl + **Tab**, click một xương, rồi **R** để xoay nó.

Dựng xương (**Tab**, Edit Mode):

| Thao tác | Phím / chuột |
| --- | --- |
| Chọn | Click vào khớp, hoặc vào thân xương để chọn cả hai khớp của nó; Shift + click và kéo khung như ở mesh; **A** chọn tất cả |
| Di chuyển / xoay / co giãn các khớp | **G** / **R** / **S** |
| Cho xương mới mọc ra từ khớp đang chọn | **E** rồi rê chuột, hoặc Ctrl + click vào chỗ đặt khớp mới |
| Cắt đôi xương | Nút **Subdivide** |
| Làm xương y hệt ở phía bên kia (X = 0 là mặt gương) | Nút **Mirror**; tên hai bên có đuôi `.L` và `.R`. Bên kia có sẵn rồi thì được đặt lại cho đối xứng |
| Xoá xương | **X** hoặc Del; xương bám vào nó chuyển sang bám vào xương phía trước |
| Đổi tên | Chọn một xương rồi sửa ô *Name* ở góc khung nhìn |

Tạo dáng (Ctrl + **Tab**, Pose Mode):

| Thao tác | Phím / chuột |
| --- | --- |
| Xoay / co giãn xương | Tay cầm, hoặc **R** / **S**; các xương bám vào nó đi theo |
| Kéo xương | **G**: xương nối liền với xương phía trước thì quay về phía chuột, xương rời thì di chuyển |
| Trả về lúc đầu | Alt + **R** / Alt + **G** / Alt + **S** bỏ phần xoay / di chuyển / co giãn của các xương đang chọn (không chọn gì là tất cả); nút **Clear pose** bỏ cả ba |

Trong lúc dựng xương hay sửa hình của mesh, mesh hiện ở tư thế ban đầu; thoát ra thì tư thế đã đặt trở lại.

Editor tự tính xương nào kéo đỉnh nào: xương ở gần kéo nhiều, và chỗ hai xương gặp nhau thì chuyển dần. Nó tự tính lại
khi bạn sửa hình của mesh hay dời khớp; với mesh trên 100.000 đỉnh, việc đó mất khoảng nửa giây ở nền, và mesh giữ hình
cũ cho tới lúc xong. Mục *Bones* ở tab *Object* của mesh có thêm:

- *Follows*: theo mọi xương ở gần, chỉ theo một xương (cho vật cứng như mũ hay kiếm), hoặc không theo xương nào;
- **Renew weights**: tính lại, sau khi bạn đã dời cả mesh hoặc cả bộ xương đi chỗ khác;
- **Apply pose**: biến tư thế đang thấy thành hình thật của mesh; từ đó nó thôi theo xương.

Giới hạn hiện tại:

- Chưa tự tạo keyframe cho xương được, chưa sửa trọng số bằng tay (weight paint), chưa có IK, và chưa có phím để xoay
  xương quanh trục của chính nó.
- Model có xương sẵn trong file thì vẫn dùng xương của nó. Muốn gắn mesh đó vào bộ xương tự dựng thì bấm
  **Convert to mesh** ở mục *Animation* trước.
- Đèn, nguồn hạt và nhóm nằm trong bộ xương thì đi theo cả bộ xương, không theo từng xương.
- Xoá bộ xương thì các mesh của nó cũng bị xoá, như với mọi object cha.

### Animation

Mở một file glTF / GLB có animation thì nó chạy ngay, và một thanh thời gian hiện ra bên dưới khung nhìn: nút **Play** /
**Pause** (hoặc phím Space), và thanh trượt để tua. Chọn một phần của model rồi vào mục *Animation* ở tab *Object* để:

- chọn *Clip* khác, hoặc *None (rest pose)* để model đứng yên. Mọi phần của model đổi theo; nếu nhân bản cả model thì mỗi
  bản chạy clip riêng được;
- bấm **Convert to mesh** để biến tư thế đang thấy thành một mesh thường. Mesh có animation phải qua bước này thì mới sửa
  được trong Edit Mode hay thêm modifier.

Lưu dự án và xuất GLB đều giữ lại xương, morph target và mọi clip theo đúng chuẩn glTF, để phần mềm khác cũng đọc được.
Dự án mở ra thì animation đứng ở đầu.

Giới hạn hiện tại: chỉ chạy animation có sẵn trong file, chưa tự tạo keyframe được, và chưa chuyển mượt từ clip này sang
clip khác.

### Xuất ảnh

Nút **Export PNG…** hỏi kích thước ảnh và cách vẽ:

- *Real time*: giống hệt trong viewport, kể cả chế độ xem đang chọn; có ngay.
- *Path tracing*: đi theo đường của từng tia sáng, nên bóng đổ mềm, phản chiếu, khúc xạ qua kính và ánh sáng hắt giữa các
  vật đều đúng. Ảnh càng nhiều *Samples* thì càng ít hạt nhiễu, và thời gian tăng theo đúng bấy nhiêu; *Denoise* làm mịn
  phần nhiễu còn lại.

Path tracing chạy ở nền trên CPU: thanh trạng thái hiện phần trăm, thời gian còn lại và nút **Cancel**, và trong lúc đó
vẫn sửa scene tiếp được (ảnh giữ scene ở lúc bấm nút). Một ảnh Full HD với 16 samples mất từ 7 tới 30 giây trên máy
i5-13420H, tuỳ scene; 64 samples thì gấp bốn.

Ánh sáng tụ lại sau kính (caustic) không được tính, và map AO bị bỏ qua vì path tracing tự tính được phần đó.

### Xuất và mở lại model

Nút **Export model…** ghi các mesh đang chọn và mọi thứ thuộc về chúng ra một file `.glb`; không chọn gì thì ghi mọi
mesh đang hiện, kể cả sàn. Mở lại bằng **Open model…**: mọi thứ ở đúng chỗ cũ trong cây, mesh vẫn còn các mặt nhiều
cạnh, đường cong vẫn còn điểm điều khiển, vật liệu vẫn còn node, modifier vẫn chỉnh tiếp được, bộ xương vẫn tạo dáng
tiếp được.

Blender và các phần mềm khác cũng mở được file này, nhưng chỉ thấy những gì glTF có: tam giác và vật liệu thường. Chúng
không thấy node (thay vào đó là các giá trị của vật liệu lúc tắt *Use Nodes*) và subsurface. Bộ xương thành xương và
skin của glTF, đứng ở tư thế lúc xuất. Khi một map phải gộp với map khác (alpha vào base colour, metallic với roughness)
mà hai map có tiling khác nhau, map gộp dùng tiling của map đầu.

Nếu phần mềm khác đã sửa mesh hoặc vật liệu rồi lưu lại, editor lấy bản đã sửa đó, nên không còn điểm điều khiển hay node
của phần bị sửa. File GLB xuất ra không chứa đèn, nguồn hạt, môi trường và các giá trị ở tab *Render*; muốn giữ cả những
thứ đó thì [lưu dự án](#lưu-dự-án).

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
