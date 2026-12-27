<div dir="rtl">

# SitakoEssentials 🇮🇷

> مجموعه کامل اسنشالز سروایول برای Paper 1.20.1 — اقتصاد Vault، سیستم TPA کلیکی، منوی Home، تاریخچه Back، پرواز با افکت و وارپ

**نسخه:** `1.0.0` · **پلتفرم:** `Paper 1.20+` · **جاوا:** `17+` · **فایل‌های سورس:** `21 اصلی / 1 تست`

---

## نحوه کارکرد پلاگین

هسته اصلی امکانات سروایول و تأمین‌کننده اقتصاد Vault برای سرور است. شامل سیستم درخواست تلپورت کلیکی (`/tpa`, `/tpahere`)، منوهای گرافیکی Homes و Warps، تاریخچه چندمرحله‌ای `/back`، پرواز امن همراه با تریل، ایمیل درون‌گیم و ابزارهای روزمره سروایول در یک پلاگین سبک و بهینه.

## ویژگی‌های کلیدی

- ارائه‌دهنده رسمی اقتصاد Vault با سیستم انتقال و مدیریت پول.
- درخواست‌های تلپورت کلیکی MiniMessage (`/tpa`, `/tpaccept`, `/tpdeny`, `/tptoggle`, `/tpauto`).
- منوی گرافیکی خانه‌ها (Homes)، وارپ‌ها، `/back` چندمرحله‌ای، پرواز با افکت و نامه آفلاین.

## دستورات (Commands)

| دستور | نحوه استفاده | توضیح |
| :--- | :--- | :--- |
| `/tpa` | `/tpa <player>` | Request to teleport to another player |
| `/tpahere` | `/tpahere <player>` | Request another player to teleport to you |
| `/tpaall` | `/tpaall` | Request all online players to teleport to you |
| `/tpaccept` | `/tpaccept [player]` | Accept a pending teleport request |
| `/tpdeny` | `/tpdeny [player]` | Deny a pending teleport request |
| `/tpacancel` | `/tpacancel [player]` | Cancel your outgoing teleport request |
| `/tptoggle` | `/tptoggle` | Toggle incoming teleport requests on or off |
| `/tpauto` | `/tpauto` | Toggle auto-accepting incoming teleport requests |

## دسترسی‌ها (Permissions)

| نود دسترسی | پیش‌فرض | توضیح |
| :--- | :---: | :--- |
| `sitakoessentials.*` | `op` | Full SitakoEssentials access |
| `sitakoessentials.admin` | `op` | — |
| `sitakoessentials.teleport.warmup.bypass` | `op` | — |
| `sitakoessentials.sethome.unlimited` | `op` | — |
| `sitakoessentials.fly` | `op` | — |
| `sitakoessentials.fly.safelogin` | `op` | — |
| `sitakoessentials.fly.trail` | `op` | — |
| `sitakoessentials.fly.others` | `op` | — |
| `sitakoessentials.tpa` | `true` | — |
| `sitakoessentials.tpaccept` | `true` | — |
| `sitakoessentials.tpdeny` | `true` | — |
| `sitakoessentials.tpacancel` | `true` | — |
| `sitakoessentials.tptoggle` | `true` | — |
| `sitakoessentials.tpauto` | `true` | — |
| `sitakoessentials.tpahere` | `op` | — |
| `sitakoessentials.home` | `true` | — |
| `sitakoessentials.sethome` | `true` | — |
| `sitakoessentials.delhome` | `true` | — |
| `sitakoessentials.renamehome` | `true` | — |
| `sitakoessentials.back` | `true` | — |
| *(+50 مورد دیگر)* | — | لیست کامل در `src/main/resources/plugin.yml` |

## تنظیمات و پیش‌نیازها

- دیتابیس سبک و سریع **SQLite** (حالت WAL)
- اتصال به **Vault API**
- ادغام‌های اختیاری: `Vault`
- بخش‌های `config.yml`: `prefix`، `migration`، `economy`، `teleport`، `homes`، `flight`، `afk`، `repair`، `heal`، `feed`، `smelt`، `skull`، `near`، `vaults`، `rules`

## بیلد و نصب (Build & Install)

</div>

```bash
mvn clean package
```

<div dir="rtl">

1. فایل `.jar` ساخته‌شده را از پوشه `target/` به پوشه `plugins/` سرور خود منتقل کنید.
2. سرور را ری‌استارت کنید تا فایل‌های تنظیمات پیش‌فرض ساخته شوند.

---

ساخته‌شده با ❤️ توسط **saeed1234** 🇮🇷 — توسعه‌دهنده پلاگین‌های اختصاصی ماینکرفت (**TakoMC / Sitako**)

</div>
