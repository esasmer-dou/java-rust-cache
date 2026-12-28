# java-rust-cache 0.18.0

## English

Eliminates JCA, JUL, Stream, regex, and codegen lambda class loading across Redis cache client and projection readers.

- **Pure-Java Digest & Parsing:** Removes JCA/JUL/Stream/regex init in native staging, settings, and writers (all 0 classes).
- **Zero-Lambda Codegen:** Projection reader processor emits zero `LambdaMetafactory` calls (16 to 0 on generated readers).
- **Measured OpenJ9 Gains:** Cuts writer startup by 266 classes (-21%, -6.1 MiB peak RSS) and reader by 205 (-9.8 MiB RSS).

---

## Türkçe

Redis cache istemcisi ve projeksiyon okuyucularında JCA, JUL, Stream, regex ve codegen lambda sınıf yükünü kaldırır.

- **Saf Java Hash ve Ayrıştırma:** Native staging, ayar ve writer açılışında JCA/JUL/Stream/regex yükü sıfıra indi.
- **Sıfır-Lambda Codegen:** Üretilen projeksiyon okuyucularında `LambdaMetafactory` çağrıları 16'dan 0'a düşürüldü.
- **Ölçülü OpenJ9 Kazancı:** Writer açılışında 266 sınıf (-%21, -6,1 MiB tepe RSS), reader'da 205 sınıf (-9,8 MiB RSS).
