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
- **Hạt:** nguồn phát là một object trong scene; chỉnh tốc độ phát, tuổi thọ, trọng lực, gió, màu và kích thước theo tuổi;
  va chạm sàn; có mẫu lửa, khói, tia lửa, tuyết.
- **Hậu kỳ:** HDR, tone mapping (ACES, AgX, Reinhard), bloom, SSAO, FXAA, depth of field, motion blur.
- **Editor:** danh sách object, bảng thuộc tính, click để chọn, phím G / R / S, undo / redo, xuất PNG.
- **Nạp model** OBJ + MTL và glTF / GLB (có Draco).

## Module

```
app ──► ui ──► engine ──► render ──► core
         └───► importer ─────────────┘
```

| Module | Việc duy nhất |
| --- | --- |
| `core` | Dữ liệu: mesh, vật liệu, texture, đèn, hạt, scene. Không OpenGL, không JavaFX |
| `render` | Vẽ một `SceneSnapshot` bằng OpenGL |
| `engine` | Giữ render thread; là phần render duy nhất UI được gọi |
| `importer` | Đọc file model (OBJ + MTL, glTF / GLB) thành mesh và vật liệu của `core` |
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

Thêm object bằng menu **Add** (hình cơ bản, đèn, nguồn hạt); thuộc tính nằm ở các tab *Object*, *World*, *Render* bên phải.

Để dùng vật liệu mẫu: chọn một mesh, rồi ở tab *Object*, dòng *Preset*, bấm **Choose…** và chọn trong nhóm *Plastic*,
*Metal*, *Fabric* hay *Other*. Mẫu thay toàn bộ vật liệu cũ (Ctrl + Z để lấy lại); sau đó mọi giá trị và texture đều chỉnh
tiếp được.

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
