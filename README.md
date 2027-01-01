# صدانویس (SedaNevis)

<div dir="rtl">

<p align="center"><img src="docs/about.png" width="320" alt="صفحهٔ دربارهٔ صدانویس"></p>

ساختهٔ [داریوش برزوئی](https://github.com/daryooshborzuei)

کیبورد صوتی آفلاین برای ویندوز: شورت‌کات را نگه دارید، فارسی یا انگلیسی صحبت کنید، رها کنید؛ متن در محل نشانگر نوشته می‌شود.

- **کاملاً آفلاین:** موتور و مدل‌ها داخل خود فایل exe هستند و برنامه هیچ کد شبکه‌ای ندارد.
- **فارسی و انگلیسی،** با تشخیص خودکار زبان هر دیکته.
- **بدون نصب:** یک فایل exe. ویندوز ۱۰ یا ۱۱ نسخهٔ ۶۴ بیتی.

## استفاده

1. فایل `SedaNevis.exe` را از [صفحهٔ انتشار](https://github.com/daryooshborzuei/SedaNevis/releases/latest) بگیرید و اجرا کنید. آیکون میکروفون کنار ساعت ویندوز ظاهر می‌شود.
2. نشانگر را در هر برنامه‌ای که می‌خواهید بگذارید.
3. کلیدهای `Ctrl + Win` را نگه دارید، صحبت کنید و رها کنید. زدن `Esc` هنگام صحبت یعنی انصراف.

این فایل امضای دیجیتال ندارد؛ اگر ویندوز هشدار داد، گزینهٔ More info و سپس Run anyway را بزنید.

با کلیک روی آیکون می‌توانید شورت‌کات، زبان گفتار، روش نوشتن (تایپ یا چسباندن)، واژه‌های اختصاصی و اجرای خودکار با ویندوز را تنظیم کنید.

**واژه‌های اختصاصی:** نام‌ها و اصطلاحات تخصصی را در فایلی که از منو باز می‌شود بنویسید، هر کدام در یک خط.

## محدودیت‌ها

- هر دیکته به یک زبان نوشته می‌شود؛ واژهٔ انگلیسی وسط جملهٔ فارسی معمولاً به خط فارسی می‌آید.
- در پنجره‌ای که با دسترسی Administrator باز شده، فقط وقتی می‌نویسد که خود برنامه هم Run as administrator شده باشد.
- هر دیکته حداکثر ۱۰ دقیقه است.

## سازنده

ایده، طراحی و ساخت: **داریوش برزوئی**، [github.com/daryooshborzuei](https://github.com/daryooshborzuei)

</div>

## English

Created by [Daryoosh Borzuei](https://github.com/daryooshborzuei). Download: [latest release](https://github.com/daryooshborzuei/SedaNevis/releases/latest).

An offline push-to-talk voice keyboard for Windows 10/11 (x64). Hold `Ctrl + Win`, speak Persian or English, release, and the text is typed at the cursor. The language is detected for each dictation. Engine and models are inside the single exe; the program has no network code. Click the tray icon for the settings (the menu can be switched to English).

Settings and your own word list are kept in `%LOCALAPPDATA%\SedaNevis`. Audio and recognized text are never written to disk.

## Building

With a current stable [Rust](https://rustup.rs) and the Visual Studio C++ build tools:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\get-models.ps1
cargo build --release      # target\release\SedaNevis.exe
```

On Linux: `scripts/get-models.sh`, mingw-w64, and `cargo build --release --target x86_64-pc-windows-gnu`.

`SedaNevis.exe --transcribe in.wav out.txt [fa|en]` recognizes a 16 kHz mono 16-bit WAV file, for testing.

## Credits

Speech recognition: [TinyASR](https://github.com/dkaraush/tinyasr) ([models](https://huggingface.co/TelegramMessenger/TinyASR)), Apache 2.0. Voice activity detection: [Silero VAD](https://github.com/snakers4/silero-vad), MIT. SedaNevis itself: Apache 2.0. See [NOTICE](NOTICE).
