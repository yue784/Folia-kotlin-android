package dev.folia.domain.lyrics.icuFolia

// Generated from folia-major test/unit/lyrics/icuFolia/corpus.ts (GOLDEN + KNOWN_GAPS).
internal data class CorpusCase(val text: String, val expected: String)

internal data class KnownGapCase(val text: String, val current: String, val wanted: String)

internal val GOLDEN_CORPUS: List<CorpusCase> = listOf(
    // zh/particles
    CorpusCase("你是我心里的一场雨", "你/是/我/心里的/一场/雨"),
    CorpusCase("故事的结局总是来得太晚", "故事的/结局/总是/来得/太晚"),
    CorpusCase("我们一起走过的那些日子啊", "我们/一起/走过的/那些/日子啊"),
    CorpusCase("风吹散了往事如烟", "风/吹散了/往事如烟"),
    CorpusCase("你还会想起我吗", "你/还/会/想起/我吗"),
    CorpusCase("街角的咖啡店亮着灯", "街角的/咖啡店/亮着/灯"),
    CorpusCase("把所有的思念写进信里", "把/所有的/思念/写进/信里"),
    CorpusCase("月光洒在安静的湖面", "月光/洒/在/安静的/湖面"),
    CorpusCase("慢慢地走回家", "慢慢地/走/回家"),
    CorpusCase("终于得到了自由", "终于/得到了/自由"),
    CorpusCase("你说过的话我都记得", "你/说过的/话/我/都/记得"),
    CorpusCase("如果可以的话", "如果/可以的/话"),
    // zh/particle-characters-as-content-words
    CorpusCase("天和地之间只剩下我", "天/和/地/之间/只/剩下/我"),
    CorpusCase("的确是我错了", "的确/是/我/错了"),
    CorpusCase("别着急慢慢来", "别着急/慢慢来"),
    CorpusCase("我了解你的心", "我/了解/你的/心"),
    CorpusCase("脚下的大地", "脚下的/大地"),
    CorpusCase("你过来", "你/过来"),
    // zh/idioms-and-reduplication
    CorpusCase("我在人山人海里等你", "我/在/人山人海/里/等/你"),
    CorpusCase("可有可无的人", "可有可无的/人"),
    CorpusCase("一见钟情的那天", "一见钟情的/那天"),
    CorpusCase("千言万语说不出口", "千言万语/说不出口"),
    CorpusCase("轻轻地告诉你", "轻轻地/告诉/你"),
    CorpusCase("我们看看海吧", "我们/看看/海吧"),
    CorpusCase("走走停停", "走走停停"),
    // zh/numbers-names-ambiguity
    CorpusCase("那年我十七岁", "那年/我/十七岁"),
    CorpusCase("等了三千年", "等了/三千年"),
    CorpusCase("下了一场大雨", "下了/一场/大雨"),
    CorpusCase("长江的水向东流", "长江的/水/向东流"),
    CorpusCase("在北京的冬天", "在/北京的/冬天"),
    CorpusCase("结婚的和尚未结婚的", "结婚的/和/尚未/结婚的"),
    CorpusCase("乒乓球拍卖完了", "乒乓球/拍卖/完了"),
    // zh/interjections-and-vocables
    CorpusCase("啊我的爱人", "啊/我的/爱人"),
    CorpusCase("啦啦啦啦", "啦啦啦啦"),
    CorpusCase("哦哦哦", "哦哦哦"),
    CorpusCase("爱爱爱", "爱/爱/爱"),
    CorpusCase("我想要穿越这座城市的所有街道去找寻你留下的每一个足迹", "我/想要/穿越/这座/城市的/所有/街道/去/找寻/你/留下的/每/一个/足迹"),
    // zh-Hant/taiwan
    CorpusCase("後來我們終於明白", "後來/我們/終於/明白"),
    CorpusCase("眼淚落在記憶的角落", "眼淚/落/在/記憶的/角落"),
    CorpusCase("時間過得太快了", "時間/過得/太快了"),
    CorpusCase("你說過的話我都記得", "你/說過的/話/我/都/記得"),
    CorpusCase("城市的燈火漸漸熄滅", "城市的/燈火/漸漸/熄滅"),
    CorpusCase("在夢裡見到你", "在/夢裡/見到/你"),
    CorpusCase("看著你的眼睛", "看著/你的/眼睛"),
    // zh-Hant/mixed-forms
    CorpusCase("我爱你們", "我/爱/你們"),
    // zh-Hant/simplifier-keeps-simplified
    CorpusCase("为什么你还不明白", "为什么/你/还/不/明白"),
    CorpusCase("他是著名的歌手", "他/是/著名的/歌手"),
    CorpusCase("我一直想著你", "我/一直/想著/你"),
    CorpusCase("這首歌是他的著作", "這/首歌/是/他的/著作"),
    // yue
    CorpusCase("冇人會明白我嘅心事", "冇人/會/明白/我嘅/心事"),
    CorpusCase("我哋唔使再講嘢", "我哋/唔使/再/講/嘢"),
    CorpusCase("佢哋今晚唔返嚟", "佢哋/今晚/唔/返嚟"),
    CorpusCase("點解你唔講", "點解/你/唔/講"),
    CorpusCase("我真係好鍾意你", "我/真係/好/鍾意/你"),
    // ja/bunsetsu
    CorpusCase("君の声が聞こえる", "君の/声が/聞こえる"),
    CorpusCase("僕らは今夜も眠れない", "僕らは/今夜も/眠れない"),
    CorpusCase("忘れた物を取りに帰る", "忘れた/物を/取りに/帰る"),
    CorpusCase("明日へ走り出せ", "明日へ/走り出せ"),
    CorpusCase("夢ならばどれほどよかった", "夢ならば/どれほど/よかった"),
    // ja/scripts-and-marks
    CorpusCase("ラブソングを歌おう", "ラブソングを/歌おう"),
    CorpusCase("時々思い出す", "時々/思い出す"),
    CorpusCase("三ヶ月が過ぎた", "三ヶ月が/過ぎた"),
    CorpusCase("あなたのことがすきです", "あなたの/ことが/すきです"),
    CorpusCase("コーヒーとチョコレート", "コーヒーと/チョコレート"),
    CorpusCase("ありがとう", "ありがとう"),
    CorpusCase("永遠", "永遠"),
    CorpusCase("運命", "運命"),
    CorpusCase("ｶﾀｶﾅで書いた", "ｶﾀｶﾅで/書いた"),
    // ko
    CorpusCase("너를 사랑하고 있어 오늘도", "너를/사랑하고/있어/오늘도"),
    CorpusCase("보고 싶다 정말", "보고/싶다/정말"),
    // th
    CorpusCase("ฉันรักเธอ", "ฉัน/รัก/เธอ"),
    CorpusCase("คิดถึงเธอทุกวัน", "คิดถึง/เธอ/ทุก/วัน"),
    // other-scripts
    CorpusCase("Я люблю тебя", "Я/люблю/тебя"),
    CorpusCase("أحبك يا قلبي", "أحبك/يا/قلبي"),
    CorpusCase("אני אוהב אותך", "אני/אוהב/אותך"),
    CorpusCase("मैं तुमसे प्यार करता हूँ", "मैं/तुमसे/प्यार/करता/हूँ"),
    CorpusCase("Aku cinta kamu", "Aku/cinta/kamu"),
    CorpusCase("Herzschmerz und Sehnsucht", "Herzschmerz/und/Sehnsucht"),
    CorpusCase("Ich wünsch mir", "Ich/wünsch/mir"),
    CorpusCase("ຂ້ອຍຮັກເຈົ້າ", "ຂ້ອຍ/ຮັກ/ເຈົ້າ"),
    CorpusCase("ខ្ញុំស្រលាញ់អ្នក", "ខ្ញុំ/ស្រលាញ់/អ្នក"),
    CorpusCase("Em của ngày hôm qua", "Em/của/ngày/hôm/qua"),
    // latin
    CorpusCase("I don't wanna sleep tonight", "I/don't/wanna/sleep/tonight"),
    CorpusCase("rock-and-roll never dies", "rock-and-roll/never/dies"),
    CorpusCase("a well‐known story", "a/well‐known/story"),
    CorpusCase("Dime que sí, mi amor", "Dime/que/sí/,/mi/amor"),
    CorpusCase("c'est la vie", "c'est/la/vie"),
    CorpusCase("café au lait", "café/au/lait"),
    CorpusCase("nine - five", "nine/-/five"),
    // mixed
    CorpusCase("Baby 我想你想到失眠", "Baby/我/想/你/想到/失眠"),
    CorpusCase("你是我的 sunshine 照亮我的心", "你/是/我的/sunshine/照亮/我的/心"),
    CorpusCase("I love you 君が好き", "I/love/you/君が/好き"),
    CorpusCase("Never give up 明日へ", "Never/give/up/明日へ"),
    CorpusCase("너를 사랑해 forever", "너를/사랑해/forever"),
    CorpusCase("ฉันรักเธอ baby", "ฉัน/รัก/เธอ/baby"),
    CorpusCase("さよなら 再见了青春", "さよなら/再见了/青春"),
    CorpusCase("K-pop 和 J-pop", "K-pop/和/J-pop"),
    // lyric/vocables-and-labels
    CorpusCase("la la la", "la/la/la"),
    CorpusCase("Oh oh oh yeah", "Oh/oh/oh/yeah"),
    CorpusCase("我等你 (等你)", "我/等/你/(/等/你/)"),
    CorpusCase("作词：林夕", "作词/：/林夕"),
    CorpusCase("Rap: 我的梦想", "Rap/:/我的/梦想"),
    // lyric/marks-and-spacing
    CorpusCase("好想你～", "好想你/～"),
    CorpusCase("会いたい〜", "会いたい/〜"),
    CorpusCase("再见了……", "再见了/…/…"),
    CorpusCase("我爱你　我想你", "我爱你/我/想/你"),
    CorpusCase("hello   world", "hello/world"),
    // punctuation
    CorpusCase("你好，世界！", "你好/，/世界/！"),
    CorpusCase("「夢」を見た", "「/夢/」/を/見た"),
    CorpusCase("啊——", "啊/—/—"),
    CorpusCase("（间奏）", "（/间奏/）"),
    CorpusCase("爱你 ❤️ 永远", "爱/你/❤️/永远"),
    CorpusCase("2024 年的夏天", "2024/年的/夏天"),
    // unicode
    CorpusCase("𠮷野家", "𠮷/野家"),
    CorpusCase("葛󠄀城的雨", "葛󠄀/城的/雨"),
    CorpusCase("我爱​你", "我/爱/​/你"),
    CorpusCase("hello world", "hello/world"),
    CorpusCase("ＬＯＶＥ 你", "ＬＯＶＥ/你"),
    CorpusCase("①我爱你", "①/我爱你"),
    CorpusCase("👨‍👩‍👧一家人", "👨‍👩‍👧/一家人"),
)

internal val KNOWN_GAPS: List<KnownGapCase> = listOf(
    KnownGapCase("我们看过的桜の花", "我们看过的桜の/花", "我们/看过的/桜の/花"),
    KnownGapCase("桜の花びらが舞い落ちる夜に", "桜の/花びらが/舞い/落ちる/夜に", "桜の/花びらが/舞い落ちる/夜に"),
    KnownGapCase("さよならの向こう側", "さよならの/向こう/側", "さよならの/向こう側"),
    KnownGapCase("雨上がりの空に虹がかかって君の笑顔を思い出した", "雨上がりの/空に/虹が/かかって/君の笑/顔を/思い出した", "雨上がりの/空に/虹が/かかって/君の/笑顔を/思い出した"),
    KnownGapCase("穿著那件外套", "穿著/那/件/外套", "穿著/那件/外套"),
    KnownGapCase("喺夢裏見到你", "喺/夢/裏/見到/你", "喺/夢裏/見到/你"),
)
