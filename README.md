# Simple Render (Java)

Engine render 3D và editor nhỏ kiểu Blender, viết bằng Java 21, LWJGL (OpenGL 3.3) và JavaFX.
Mục tiêu của project: **đơn giản, dễ đọc, kiến trúc rõ ràng**.

- **Ánh sáng:** vật liệu PBR; đèn sun, point, spot, area đều có bóng đổ; môi trường là màu trơn, bầu trời tự sinh hoặc ảnh HDRI.
- **Texture:** map màu, metallic, roughness, normal, AO, emissive, alpha; mỗi map chỉnh được tiling, offset, góc xoay UV;
  texture tự sinh (noise, voronoi, gạch, caro).
- **Hạt:** nguồn phát là một object trong scene; chỉnh tốc độ phát, tuổi thọ, trọng lực, gió, màu và kích thước theo tuổi;
  va chạm sàn; có mẫu lửa, khói, tia lửa, tuyết.
- **Hậu kỳ:** HDR, tone mapping (ACES, AgX, Reinhard), bloom, SSAO, FXAA, depth of field, motion blur.
- **Editor:** danh sách object, bảng thuộc tính, click để chọn, phím G / R / S, undo / redo, xuất PNG.
- **Nạp model** OBJ + MTL và glTF / GLB (có Draco) qua plugin.

## Module

```
app ──► ui ──► engine ──► render ──► core
 └────► plugin-host ──► plugin-api ──► core
              plugins ──────┘
```

| Module | Việc duy nhất |
| --- | --- |
| `core` | Dữ liệu: mesh, vật liệu, texture, đèn, hạt, scene. Không OpenGL, không JavaFX |
| `render` | Vẽ một `SceneSnapshot` bằng OpenGL |
| `engine` | Giữ render thread; là phần render duy nhất UI được gọi |
| `plugin-api` / `plugin-host` | Interface cho plugin / phần nạp plugin (PF4J) |
| `ui` | Editor JavaFX |
| `app` | Hàm `main`, nối các phần lại |
| `plugins/obj-plugin`, `plugins/gltf-plugin` | Importer, chỉ thấy `plugin-api` |

Mỗi module chỉ thấy những module nó khai báo trong `build.gradle`, nên import sai chiều (ví dụ `ui` gọi thẳng `render`,
hay plugin gọi `engine`) thì Gradle báo lỗi biên dịch ngay.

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

Chi tiết về luồng render, thread và cách mở rộng: [docs/RENDER_ARCHITECTURE.md](docs/RENDER_ARCHITECTURE.md).
