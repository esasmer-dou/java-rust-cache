# java-rust-cache 0.18.0

Redis cache istemcisi ve projeksiyon okuyucularında JCA, JUL, Stream, regex ve codegen lambda sınıf yükünü kaldırır.

- **Saf Java Hash ve Ayrıştırma:** Native staging, ayar ve writer açılışında JCA/JUL/Stream/regex yükü sıfıra indi.
- **Sıfır-Lambda Codegen:** Üretilen projeksiyon okuyucularında `LambdaMetafactory` çağrıları 16'dan 0'a düşürüldü.
- **Ölçülü OpenJ9 Kazancı:** Writer açılışında 266 sınıf (-%21, -6,1 MiB tepe RSS), reader'da 205 sınıf (-9,8 MiB RSS).
