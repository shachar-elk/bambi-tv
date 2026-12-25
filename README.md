# BAMBI.TV

אפליקציית טלוויזיה חיה בעברית ל־Android TV / Google TV (אנדרואיד 5 ומעלה). הערוצים מגיעים מ־[iptv-org](https://github.com/iptv-org/iptv).

- **מסך ראשי**: שידורים חיים במשבצות גדולות, ומתחת תפריטים: סדרות, ילדים, ספורט, סרטים, אחרים.
- **מועדפים**: לחיצה ארוכה על ערוץ מוסיפה אותו, בלי להוציא אותו מהתפריט הרגיל שלו.
- **תפריטי מדינות**: ערוצים מחו״ל מופיעים במסך הראשי תחת המדינה שלהם.
- **הוספת ערוצים**: לפי מדינה, קטגוריה או חיפוש בכל העולם.
- **בזמן צפייה**: למעלה/למטה מחליף ערוץ, אישור פותח רשימה, ספרות קופצות לערוץ.

- **לוח שידורים**: מה משודר עכשיו, תקציר, ומה בהמשך היום ומחר. `tools/guide.py` בונה אותו כל שלוש שעות מהלוחות הציבוריים [il-epg](https://github.com/amitu20/il-epg) ו־[israel-epg](https://github.com/Niroba21/israel-epg).
- **עצירה וחזרה אחורה**: לחיצה ארוכה על אישור בזמן צפייה. כמה אפשר לחזור תלוי במה שכל ערוץ שומר.
- **עדכונים**: האפליקציה בודקת את `release/version.json` ומציעה להתקין גרסה חדשה.

[הורדת הגרסה האחרונה](https://github.com/shachar-elk/bambi-tv/raw/main/release/BAMBI.TV.apk)

## פרסום גרסה

מעלים את `versionCode` ואת `versionName`, בונים, מעתיקים את ה־APK ל־`release/` ומעדכנים את `release/version.json` (כולל `sha256`).

## בנייה

דרושים JDK 17+‎ ו־Android SDK 35 (הנתיב ב־`local.properties`).

    gradle assembleRelease      # app/build/outputs/apk/release/app-release.apk
    gradle testDebugUnitTest    # דורש אינטרנט

החתימה נקראת מ־`keystore.properties` ומ־`bambi.jks`, שאינם נשמרים ב־git. בלעדיהם אי אפשר להוציא עדכון שיותקן מעל הגרסה הקיימת.
