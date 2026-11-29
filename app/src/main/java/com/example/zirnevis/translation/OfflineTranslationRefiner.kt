package com.example.zirnevis.translation

import java.util.Locale

data class SourceTermFlags(
    val hasIntimateContext: Boolean = false,
    val hadCockDick: Boolean = false,
    val hadPussyCunt: Boolean = false,
    val hadHorny: Boolean = false,
    val hadAssButt: Boolean = false,
    val hadAsshole: Boolean = false,
    val hadBitch: Boolean = false,
    val hadBoobsTits: Boolean = false,
    val hadTurnOn: Boolean = false,
    val hadMakeLove: Boolean = false,
    val hadHaveSex: Boolean = false,
    val hadCheatOn: Boolean = false,
    val hadGetOff: Boolean = false,
    val hadGoDownOn: Boolean = false,
    val hadMakeOut: Boolean = false,
    val hadHookUp: Boolean = false,
    val hadSleepWith: Boolean = false,
    val hadHotPerson: Boolean = false,
    val hadCum: Boolean = false,
    val hadFuckSexual: Boolean = false,
    val hadFuckExclaim: Boolean = false,
    val hadBlowjob: Boolean = false,
    val hadHandjob: Boolean = false,
    val hadOrgasm: Boolean = false,
    val hadCondom: Boolean = false,
    val hadNaked: Boolean = false,
)

data class PreparedMlKitInput(
    val rewrittenEnglish: String,
    val flags: SourceTermFlags,
)

/**
 * Uncensored, context-aware offline English -> Persian refinement layer for ML Kit.
 * Resolves spoken slang, idioms, and adult/sexual/relationship terms that tiny offline
 * NMT models normally censor, drop, or mistranslate literally (e.g. cock -> خروس).
 */
object OfflineTranslationRefiner {

    private val punctuationTrimRegex = Regex("[.?!,;:\"()\\[\\]]+")
    private val whitespaceRegex = Regex("\\s+")

    private val intimateTriggerRegex = Regex(
        "\\b(" +
            "sex|sexy|sexual|sexually|horny|fuck|fucking|fucked|cock|dick|pussy|cunt|clit|clitoris|" +
            "boobs|tits|titties|nipple|nipples|cum|cumming|orgasm|climax|blowjob|handjob|oral|anal|" +
            "erection|hard-on|masturbate|masturbating|jerk off|jack off|dildo|vibrator|condom|" +
            "threesome|orgy|foreplay|lingerie|panties|naked|nude|undress|make love|making love|" +
            "made love|turn me on|turns me on|turned on|make out|making out|hook up|hooking up|" +
            "sleep with|slept with|cheat on|cheating on|cheated on|moan|moaning|spank|fetish|kinky" +
            ")\\b",
        RegexOption.IGNORE_CASE,
    )

    private val animalContextRegex = Regex(
        "\\b(rooster|chicken|hen|farm|meow|kitten|pet|veterinarian|dog|puppy|bark|donkey|mule)\\b",
        RegexOption.IGNORE_CASE,
    )

    // Direct uncensored Persian translations for common complete spoken utterances
    private val generalDirectPhrases: Map<String, String> = mapOf(
        "what the fuck" to "چه غلطی / چه خبره لعنتی!",
        "what the hell" to "چه خبره آخه!",
        "fuck you" to "گمشو / لعنت بهت!",
        "fuck off" to "گمشو بیرون!",
        "oh fuck" to "وای لعنتی!",
        "fucking hell" to "لعنتی!",
        "i don't give a fuck" to "اصلاً برام مهم نیست.",
        "i do not give a fuck" to "اصلاً برام مهم نیست.",
        "you're so hot" to "تو خیلی جذابی و هاتی.",
        "you are so hot" to "تو خیلی جذابی و هاتی.",
        "she's so hot" to "اون خیلی جذاب و سکسیه.",
        "she is so hot" to "اون خیلی جذاب و سکسیه.",
        "he's so hot" to "اون خیلی جذاب و خوش‌تیپه.",
        "he is so hot" to "اون خیلی جذاب و خوش‌تیپه.",
        "you're so sexy" to "تو خیلی سکسی هستی.",
        "you are so sexy" to "تو خیلی سکسی هستی.",
        "you look so sexy" to "خیلی سکسی به نظر می‌رسی.",
        "you turn me on" to "تو من رو تحریک می‌کنی.",
        "that turns me on" to "این من رو تحریک می‌کنه.",
        "you make me horny" to "تو من رو حشری و تحریک می‌کنی.",
        "i'm horny" to "من خیلی حشری و تحریک‌شده‌ام.",
        "i am horny" to "من خیلی حشری و تحریک‌شده‌ام.",
        "i'm so horny" to "من خیلی حشری شدم.",
        "i am so horny" to "من خیلی حشری شدم.",
        "are you horny" to "تو هم تحریک شدی؟",
        "i'm turned on" to "من کاملاً تحریک شدم.",
        "i am turned on" to "من کاملاً تحریک شدم.",
        "i'm so turned on" to "من خیلی تحریک شدم.",
        "make love to me" to "با من عشقبازی کن.",
        "let's make love" to "بیا با هم عشقبازی کنیم.",
        "let us make love" to "بیا با هم عشقبازی کنیم.",
        "have sex with me" to "با من رابطه جنسی داشته باش.",
        "i want to have sex with you" to "می‌خوام با تو رابطه جنسی داشته باشم.",
        "let's have sex" to "بیا سکس کنیم.",
        "let us have sex" to "بیا سکس کنیم.",
        "fuck me" to "با من سکس کن / لعنتی من رو بکن.",
        "fuck me harder" to "محکم‌تر با من سکس کن.",
        "i want to fuck you" to "می‌خوام با تو سکس کنم.",
        "sleep with me" to "امشب با من همبستر شو.",
        "take off your clothes" to "لباس‌هات رو دربیار.",
        "take your clothes off" to "لباس‌هات رو دربیار.",
        "get naked" to "لخت شو.",
        "suck my dick" to "آلت من رو بخور / ساک بزن.",
        "suck my cock" to "آلت من رو بخور / ساک بزن.",
        "lick my pussy" to "اندام تناسلیم رو لیس بزن.",
        "eat me out" to "برام سکس دهانی انجام بده.",
        "go down on me" to "برام سکس دهانی انجام بده.",
        "do you have a condom" to "کاندوم داری؟",
        "put a condom on" to "کاندوم بذار.",
        "use a condom" to "از کاندوم استفاده کن.",
        "i want you so bad" to "خیلی شدید می‌خوامت.",
        "i want you" to "من تو رو می‌خوام.",
        "kiss me" to "من رو ببوس.",
        "kiss me harder" to "محکم‌تر من رو ببوس.",
        "touch me" to "من رو لمس کن.",
        "touch me there" to "همون‌جا رو لمس کن.",
        "are you cheating on me" to "داری بهم خیانت می‌کنی؟",
        "he cheated on me" to "اون بهم خیانت کرد.",
        "she cheated on me" to "اون بهم خیانت کرد.",
        "stop cheating on me" to "دیگه بهم خیانت نکن.",
        "i love you" to "دوستت دارم.",
        "oh my god" to "وای خدای من!",
        "oh god" to "وای خدایا!",
    )

    // Phrases that carry specific sexual/intimate meaning when intimate context is nearby
    private val intimateContextPhrases: Map<String, String> = mapOf(
        "i'm coming" to "دارم ارضا میشم!",
        "i am coming" to "دارم ارضا میشم!",
        "i'm cumming" to "دارم ارضا میشم!",
        "i am cumming" to "دارم ارضا میشم!",
        "are you coming" to "داری ارضا میشی؟",
        "are you cumming" to "داری ارضا میشی؟",
        "cum for me" to "برای من ارضا شو.",
        "cum inside me" to "توی بدنم ارضا شو.",
        "don't stop" to "ادامه بده، متوقف نشو!",
        "do not stop" to "ادامه بده، متوقف نشو!",
        "keep going" to "همین‌طور ادامه بده!",
        "harder" to "محکم‌تر!",
        "faster" to "تندتر!",
        "slower" to "آهسته‌تر!",
        "deeper" to "عمیق‌تر!",
        "right there" to "دقیقاً همون‌جا!",
        "i'm hard" to "من تحریک شدم و نعوظ دارم.",
        "i am hard" to "من تحریک شدم و نعوظ دارم.",
        "i'm so wet" to "خیلی خیس و تحریک شدم.",
        "i am so wet" to "خیلی خیس و تحریک شدم.",
        "you're so wet" to "خیلی خیس و آماده‌ای.",
        "you are so wet" to "خیلی خیس و آماده‌ای.",
        "take it off" to "دربیارش.",
        "put it in" to "داخلش کن.",
        "does that feel good" to "حس خوبی داره؟",
        "that feels so good" to "خیلی حس فوق‌العاده‌ای داره.",
        "it feels so good" to "خیلی حس خوبی داره.",
    )

    private val cockRegex = Regex("\\b(cock|cocks)\\b", RegexOption.IGNORE_CASE)
    private val dickRegex = Regex("\\b(dick|dicks)\\b", RegexOption.IGNORE_CASE)
    private val pussyRegex = Regex("\\b(pussy|pussies|cunt|cunts)\\b", RegexOption.IGNORE_CASE)
    private val hornyRegex = Regex("\\bhorny\\b", RegexOption.IGNORE_CASE)
    private val boobsRegex = Regex("\\b(boobs|tits|titties|boob|tit)\\b", RegexOption.IGNORE_CASE)
    private val assholeRegex = Regex("\\b(asshole|assholes)\\b", RegexOption.IGNORE_CASE)
    private val assBodyRegex = Regex(
        "\\b((?:my|your|his|her|their|our|nice|big|fat|tight|hot|sexy|naked|bare)\\s+)ass\\b|\\bgrab(?:bed|bing)?\\s+(?:my|your|his|her)\\s+ass\\b",
        RegexOption.IGNORE_CASE,
    )
    private val genericAssRegex = Regex("\\bass\\b", RegexOption.IGNORE_CASE)
    private val bitchRegex = Regex("\\b(bitch|bitches)\\b", RegexOption.IGNORE_CASE)
    private val turnOnRegex = Regex(
        "\\bturn(s|ed|ing)?\\s+(me|you|him|her|them|us)\\s+on\\b|\\bturned\\s+on\\b",
        RegexOption.IGNORE_CASE,
    )
    private val makeLoveRegex = Regex("\\b(make|makes|making|made)\\s+love\\b", RegexOption.IGNORE_CASE)
    private val haveSexRegex = Regex("\\b(have|has|having|had)\\s+sex\\b", RegexOption.IGNORE_CASE)
    private val cheatOnRegex = Regex("\\bcheat(s|ed|ing)?\\s+on\\b", RegexOption.IGNORE_CASE)
    private val goDownOnRegex = Regex("\\b(go|goes|going|went)\\s+down\\s+on\\b", RegexOption.IGNORE_CASE)
    private val eatOutRegex = Regex(
        "\\b(eat|eats|eating|ate)\\s+(me|you|him|her|them)\\s+out\\b",
        RegexOption.IGNORE_CASE,
    )
    private val getOffSafeRegex = Regex(
        "\\b(get|gets|getting|got)\\s+off\\b(?!\\s+(?:work|the|this|that|my|a|bus|train|plane|car|bed|phone|stage|couch|chair|duty|easy))",
        RegexOption.IGNORE_CASE,
    )
    private val makeOutRegex = Regex("\\b(make|makes|making|made)\\s+out\\b", RegexOption.IGNORE_CASE)
    private val hookUpRegex = Regex("\\b(hook|hooks|hooked|hooking)\\s+up\\b", RegexOption.IGNORE_CASE)
    private val sleepWithRegex = Regex("\\b(sleep|sleeps|sleeping|slept)\\s+with\\b", RegexOption.IGNORE_CASE)
    private val hotPersonRegex = Regex(
        "\\b(you(?:'re| are)|she(?:'s| is)|he(?:'s| is)|they(?:'re| are)|look(?:s|ing)?|is|are)\\s+(?:so\\s+|really\\s+|very\\s+)?hot\\b",
        RegexOption.IGNORE_CASE,
    )
    private val blowjobRegex = Regex("\\bblow\\s*jobs?\\b", RegexOption.IGNORE_CASE)
    private val handjobRegex = Regex("\\bhand\\s*jobs?\\b", RegexOption.IGNORE_CASE)
    private val jerkOffRegex = Regex("\\b(jerk|jerks|jerking|jerked|jack|jacks|jacking|jacked)\\s+off\\b", RegexOption.IGNORE_CASE)
    private val hitOnRegex = Regex("\\b(hit|hits|hitting)\\s+on\\b", RegexOption.IGNORE_CASE)
    private val breakUpRegex = Regex("\\b(break|breaks|breaking|broke)\\s+up\\s+with\\b", RegexOption.IGNORE_CASE)
    private val oneNightStandRegex = Regex("\\bone[- ]night\\s+stand\\b", RegexOption.IGNORE_CASE)
    private val fwbRegex = Regex("\\bfriends\\s+with\\s+benefits\\b", RegexOption.IGNORE_CASE)
    private val cumRegex = Regex("\\b(cum|cums|cumming)\\b", RegexOption.IGNORE_CASE)
    private val comeIntimateRegex = Regex("\\b(make\\s+\\w+\\s+come|want\\s+to\\s+come|going\\s+to\\s+come|about\\s+to\\s+come)\\b", RegexOption.IGNORE_CASE)
    private val whatTheFuckRegex = Regex("\\bwhat\\s+the\\s+fuck\\b", RegexOption.IGNORE_CASE)
    private val dontGiveAFuckRegex = Regex("\\bdo(?:n't| not)\\s+give\\s+a\\s+fuck\\b", RegexOption.IGNORE_CASE)
    private val fuckedUpRegex = Regex("\\bfucked\\s+up\\b", RegexOption.IGNORE_CASE)
    private val fuckOffRegex = Regex("\\bfuck\\s+(?:off|you)\\b", RegexOption.IGNORE_CASE)
    private val fuckSexualRegex = Regex(
        "\\b(want\\s+to\\s+fuck|wanna\\s+fuck|going\\s+to\\s+fuck|gonna\\s+fuck|let's\\s+fuck|fuck\\s+(?:me|her|him|them)|fucked\\s+(?:me|you|her|him|them)|fucking\\s+(?:me|you|her|him|them))\\b",
        RegexOption.IGNORE_CASE,
    )
    private val fuckingModifierRegex = Regex("\\bfucking\\b", RegexOption.IGNORE_CASE)
    private val bareFuckRegex = Regex("\\bfuck(ed|s|ing)?\\b", RegexOption.IGNORE_CASE)
    private val slutWhoreRegex = Regex("\\b(slut|sluts|whore|whores)\\b", RegexOption.IGNORE_CASE)
    private val motherfuckerRegex = Regex("\\bmotherfucker(s)?\\b", RegexOption.IGNORE_CASE)
    private val orgasmRegex = Regex("\\b(orgasm|orgasms|climax)\\b", RegexOption.IGNORE_CASE)
    private val condomRegex = Regex("\\bcondoms?\\b", RegexOption.IGNORE_CASE)
    private val nakedRegex = Regex("\\b(naked|nude)\\b", RegexOption.IGNORE_CASE)
    private val takeClothesOffRegex = Regex(
        "\\btake\\s+off\\s+(my|your|his|her|their|our)\\s+clothes\\b|\\btake\\s+(my|your|his|her|their|our)\\s+clothes\\s+off\\b",
        RegexOption.IGNORE_CASE,
    )

    // Leftover untranslated English word -> Persian replacements if ML Kit leaves OOV English words
    private val leftoverEnglishToPersian: List<Pair<Regex, String>> = listOf(
        Regex("\\borgasms?\\b", RegexOption.IGNORE_CASE) to "ارگاسم",
        Regex("\\bcondoms?\\b", RegexOption.IGNORE_CASE) to "کاندوم",
        Regex("\\bdildos?\\b", RegexOption.IGNORE_CASE) to "دیلدو",
        Regex("\\bvibrators?\\b", RegexOption.IGNORE_CASE) to "ویبراتور",
        Regex("\\bthreesomes?\\b", RegexOption.IGNORE_CASE) to "سکس سه‌نفره",
        Regex("\\borgy\\b", RegexOption.IGNORE_CASE) to "سکس گروهی",
        Regex("\\bforeplay\\b", RegexOption.IGNORE_CASE) to "پیش‌نوازی",
        Regex("\\blingerie\\b", RegexOption.IGNORE_CASE) to "لباس زیر سکسی",
        Regex("\\bnipples?\\b", RegexOption.IGNORE_CASE) to "نوک سینه‌ها",
        Regex("\\bclit(?:oris)?\\b", RegexOption.IGNORE_CASE) to "کلیتوریس",
        Regex("\\bfetish\\b", RegexOption.IGNORE_CASE) to "فتیش",
        Regex("\\bkinky\\b", RegexOption.IGNORE_CASE) to "شهوانی",
        Regex("\\bmasturbat(?:e|es|ed|ing|ion)\\b", RegexOption.IGNORE_CASE) to "خودارضایی",
        Regex("\\berections?\\b", RegexOption.IGNORE_CASE) to "نعوظ",
        Regex("\\bpenis\\b", RegexOption.IGNORE_CASE) to "آلت تناسلی",
        Regex("\\bvagina\\b", RegexOption.IGNORE_CASE) to "واژن",
        Regex("\\bbreasts?\\b", RegexOption.IGNORE_CASE) to "سینه‌ها",
        Regex("\\bbuttocks?\\b", RegexOption.IGNORE_CASE) to "باسن",
        Regex("\\bboobs?\\b|\\btits?\\b|\\btitties\\b", RegexOption.IGNORE_CASE) to "سینه‌ها",
        Regex("\\bdicks?\\b|\\bcocks?\\b", RegexOption.IGNORE_CASE) to "آلت تناسلی",
        Regex("\\bpuss(?:y|ies)\\b|\\bcunts?\\b", RegexOption.IGNORE_CASE) to "واژن",
        Regex("\\bhorny\\b", RegexOption.IGNORE_CASE) to "حشری و تحریک‌شده",
        Regex("\\bsexy\\b", RegexOption.IGNORE_CASE) to "سکسی",
        Regex("\\bblow\\s*jobs?\\b", RegexOption.IGNORE_CASE) to "سکس دهانی",
        Regex("\\bhand\\s*jobs?\\b", RegexOption.IGNORE_CASE) to "تحریک دستی",
        Regex("\\bcum(?:s|ming)?\\b", RegexOption.IGNORE_CASE) to "ارضا شدن",
        Regex("\\bfuck(?:ing|ed|s)?\\b", RegexOption.IGNORE_CASE) to "سکس / لعنتی",
        Regex("\\bstripper\\b", RegexOption.IGNORE_CASE) to "استریپر",
        Regex("\\bpanties\\b", RegexOption.IGNORE_CASE) to "لباس زیر زنانه",
        Regex("\\bsluts?\\b|\\bwhores?\\b", RegexOption.IGNORE_CASE) to "هرزه",
        Regex("\\bbitches?\\b", RegexOption.IGNORE_CASE) to "هرزه",
        Regex("\\bassholes?\\b", RegexOption.IGNORE_CASE) to "عوضی",
        Regex("\\bmotherfuckers?\\b", RegexOption.IGNORE_CASE) to "حروم‌زاده",
        Regex("\\banal\\b", RegexOption.IGNORE_CASE) to "مقعدی",
        Regex("\\boral\\b", RegexOption.IGNORE_CASE) to "دهانی",
        Regex("\\bnaked\\b|\\bnude\\b", RegexOption.IGNORE_CASE) to "لخت و برهنه",
        Regex("\\b(?:okay|ok)\\b", RegexOption.IGNORE_CASE) to "باشه",
        Regex("\\byeah\\b", RegexOption.IGNORE_CASE) to "آره",
        Regex("\\bhey\\b", RegexOption.IGNORE_CASE) to "هی",
        Regex("\\bwow\\b", RegexOption.IGNORE_CASE) to "وای",
        Regex("\\bplease\\b", RegexOption.IGNORE_CASE) to "لطفاً",
        Regex("\\b(?:baby|babe)\\b", RegexOption.IGNORE_CASE) to "عزیزم",
    )

    fun computeGroupIntimateContext(groups: List<SentenceCueGroup>): BooleanArray {
        val rawHasTrigger = BooleanArray(groups.size) { idx ->
            intimateTriggerRegex.containsMatchIn(groups[idx].normalizedEnglishSentence)
        }
        return BooleanArray(groups.size) { idx ->
            val from = (idx - 3).coerceAtLeast(0)
            val to = (idx + 3).coerceAtMost(groups.lastIndex)
            var found = false
            for (k in from..to) {
                if (rawHasTrigger[k]) {
                    found = true
                    break
                }
            }
            found
        }
    }

    fun tryDirectUncensoredTranslation(
        englishSentence: String,
        hasIntimateContext: Boolean,
    ): String? {
        val key = englishSentence.trim()
            .lowercase(Locale.US)
            .replace(punctuationTrimRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()
        if (key.isEmpty()) return null

        generalDirectPhrases[key]?.let { return EnglishTextNormalizer.normalizePersianSubtitle(it) }
        if (hasIntimateContext) {
            intimateContextPhrases[key]?.let { return EnglishTextNormalizer.normalizePersianSubtitle(it) }
        }
        return null
    }

    fun prepareForMlKit(
        englishSentence: String,
        hasIntimateContext: Boolean,
    ): PreparedMlKitInput {
        val hasAnimalContext = animalContextRegex.containsMatchIn(englishSentence)
        var text = englishSentence.trim()

        val flags = SourceTermFlags(
            hasIntimateContext = hasIntimateContext,
            hadCockDick = !hasAnimalContext && (cockRegex.containsMatchIn(text) || dickRegex.containsMatchIn(text)),
            hadPussyCunt = !hasAnimalContext && pussyRegex.containsMatchIn(text),
            hadHorny = hornyRegex.containsMatchIn(text),
            hadAssButt = !hasAnimalContext && (assBodyRegex.containsMatchIn(text) || (hasIntimateContext && genericAssRegex.containsMatchIn(text))),
            hadAsshole = assholeRegex.containsMatchIn(text),
            hadBitch = !hasAnimalContext && bitchRegex.containsMatchIn(text),
            hadBoobsTits = boobsRegex.containsMatchIn(text),
            hadTurnOn = turnOnRegex.containsMatchIn(text),
            hadMakeLove = makeLoveRegex.containsMatchIn(text),
            hadHaveSex = haveSexRegex.containsMatchIn(text),
            hadCheatOn = cheatOnRegex.containsMatchIn(text),
            hadGetOff = getOffSafeRegex.containsMatchIn(text),
            hadGoDownOn = goDownOnRegex.containsMatchIn(text) || eatOutRegex.containsMatchIn(text),
            hadMakeOut = makeOutRegex.containsMatchIn(text),
            hadHookUp = hookUpRegex.containsMatchIn(text),
            hadSleepWith = sleepWithRegex.containsMatchIn(text),
            hadHotPerson = hotPersonRegex.containsMatchIn(text),
            hadCum = cumRegex.containsMatchIn(text) || (hasIntimateContext && comeIntimateRegex.containsMatchIn(text)),
            hadFuckSexual = fuckSexualRegex.containsMatchIn(text),
            hadFuckExclaim = whatTheFuckRegex.containsMatchIn(text) || fuckOffRegex.containsMatchIn(text) || dontGiveAFuckRegex.containsMatchIn(text),
            hadBlowjob = blowjobRegex.containsMatchIn(text),
            hadHandjob = handjobRegex.containsMatchIn(text),
            hadOrgasm = orgasmRegex.containsMatchIn(text),
            hadCondom = condomRegex.containsMatchIn(text),
            hadNaked = nakedRegex.containsMatchIn(text) || takeClothesOffRegex.containsMatchIn(text),
        )

        // 1. Rewrite idioms & phrasal verbs into unambiguous standard English for ML Kit
        text = takeClothesOffRegex.replace(text) { m ->
            val poss = m.groupValues[1].ifBlank { m.groupValues[2] }.ifBlank { "your" }
            "remove $poss clothes"
        }
        text = turnOnRegex.replace(text) { m ->
            val obj = m.groupValues[2]
            if (obj.isNotBlank()) "excite $obj sexually" else "sexually aroused"
        }
        text = makeLoveRegex.replace(text) { m ->
            when (m.groupValues[1].lowercase(Locale.US)) {
                "makes" -> "has romantic sex"
                "making" -> "having romantic sex"
                "made" -> "had romantic sex"
                else -> "have romantic sex"
            }
        }
        text = haveSexRegex.replace(text) { m ->
            when (m.groupValues[1].lowercase(Locale.US)) {
                "has" -> "has sexual intercourse"
                "having" -> "having sexual intercourse"
                "had" -> "had sexual intercourse"
                else -> "have sexual intercourse"
            }
        }
        text = sleepWithRegex.replace(text) { m ->
            when (m.groupValues[1].lowercase(Locale.US)) {
                "sleeps" -> "has sex with"
                "sleeping" -> "having sex with"
                "slept" -> "had sex with"
                else -> "have sex with"
            }
        }
        text = hookUpRegex.replace(text) { m ->
            when (m.groupValues[1].lowercase(Locale.US)) {
                "hooks" -> "has a romantic sexual encounter"
                "hooking" -> "having a romantic sexual encounter"
                "hooked" -> "had a romantic sexual encounter"
                else -> "have a romantic sexual encounter"
            }
        }
        text = makeOutRegex.replace(text) { m ->
            when (m.groupValues[1].lowercase(Locale.US)) {
                "makes" -> "kisses passionately"
                "making" -> "kissing passionately"
                "made" -> "kissed passionately"
                else -> "kiss passionately"
            }
        }
        text = cheatOnRegex.replace(text) { m ->
            val verb = m.groupValues[0].substringBefore(' ').lowercase(Locale.US)
            when {
                verb.endsWith("s") -> "betrays"
                verb.endsWith("ing") -> "betraying"
                verb.endsWith("ed") -> "betrayed"
                else -> "betray"
            }
        }
        text = goDownOnRegex.replace(text) { m ->
            when (m.groupValues[1].lowercase(Locale.US)) {
                "goes" -> "performs oral sex on"
                "going" -> "performing oral sex on"
                "went" -> "performed oral sex on"
                else -> "perform oral sex on"
            }
        }
        text = eatOutRegex.replace(text) { m ->
            val obj = m.groupValues[2]
            when (m.groupValues[1].lowercase(Locale.US)) {
                "eats" -> "performs oral sex on $obj"
                "eating" -> "performing oral sex on $obj"
                "ate" -> "performed oral sex on $obj"
                else -> "perform oral sex on $obj"
            }
        }
        text = getOffSafeRegex.replace(text) { m ->
            when (m.groupValues[1].lowercase(Locale.US)) {
                "gets" -> "reaches orgasm"
                "getting" -> "reaching orgasm"
                "got" -> "reached orgasm"
                else -> "reach orgasm"
            }
        }
        text = jerkOffRegex.replace(text) { m ->
            val base = m.groupValues[1].lowercase(Locale.US)
            when {
                base.endsWith("s") -> "masturbates"
                base.endsWith("ing") -> "masturbating"
                base.endsWith("ed") -> "masturbated"
                else -> "masturbate"
            }
        }
        text = hitOnRegex.replace(text) { m ->
            when (m.groupValues[1].lowercase(Locale.US)) {
                "hits" -> "flirts with"
                "hitting" -> "flirting with"
                else -> "flirt with"
            }
        }
        text = breakUpRegex.replace(text) { m ->
            when (m.groupValues[1].lowercase(Locale.US)) {
                "breaks" -> "ends the relationship with"
                "breaking" -> "ending the relationship with"
                "broke" -> "ended the relationship with"
                else -> "end the relationship with"
            }
        }
        text = oneNightStandRegex.replace(text, "one-night sexual affair")
        text = fwbRegex.replace(text, "friends who have sex together")
        text = hotPersonRegex.replace(text) { m -> "${m.groupValues[1]} very attractive and sexy" }

        // 2. Disambiguate explicit/polysemous vocabulary so ML Kit won't confuse with animals or drop words
        if (!hasAnimalContext) {
            text = cockRegex.replace(text, "penis")
            text = dickRegex.replace(text, "penis")
            text = pussyRegex.replace(text, "vagina")
            text = assBodyRegex.replace(text) { m ->
                val prefix = m.groupValues[1]
                if (prefix.isNotEmpty()) "${prefix}buttocks" else m.value.replace(genericAssRegex, "buttocks")
            }
            if (hasIntimateContext) {
                text = genericAssRegex.replace(text, "buttocks")
            }
            text = bitchRegex.replace(text, "mean woman")
        }
        text = assholeRegex.replace(text, "rude jerk")
        text = motherfuckerRegex.replace(text, "terrible bastard")
        text = slutWhoreRegex.replace(text, "promiscuous woman")
        text = boobsRegex.replace(text, "breasts")
        text = hornyRegex.replace(text, "sexually aroused")
        text = blowjobRegex.replace(text, "oral sex")
        text = handjobRegex.replace(text, "manual sexual stimulation")
        text = cumRegex.replace(text) { m ->
            if (m.groupValues[1].equals("cumming", ignoreCase = true)) "having an orgasm" else "reach orgasm"
        }
        if (hasIntimateContext) {
            text = comeIntimateRegex.replace(text) { m ->
                m.value.replace("come", "reach orgasm", ignoreCase = true)
            }
        }

        // Handle "fuck" according to grammatical role
        text = whatTheFuckRegex.replace(text, "what on earth")
        text = dontGiveAFuckRegex.replace(text, "do not care at all")
        text = fuckedUpRegex.replace(text, "completely ruined")
        text = fuckSexualRegex.replace(text) { m ->
            m.value
                .replace("fucked", "had sex with", ignoreCase = true)
                .replace("fucking", "having sex with", ignoreCase = true)
                .replace("fuck", "have sex with", ignoreCase = true)
        }
        text = fuckOffRegex.replace(text, "go away to hell")
        text = fuckingModifierRegex.replace(text, "damn")
        text = bareFuckRegex.replace(text, "have sex")

        text = text.replace(whitespaceRegex, " ").trim()
        return PreparedMlKitInput(
            rewrittenEnglish = text,
            flags = flags,
        )
    }

    fun repairMlKitPersian(
        rawPersian: String,
        flags: SourceTermFlags,
    ): String {
        var text = rawPersian.trim()
        if (text.isEmpty()) return ""

        // Guard against any literal animal/object mistranslations ML Kit might still emit
        if (flags.hadCockDick) {
            text = text.replace(Regex("خروس(?:\u200C?ها)?"), "آلت تناسلی")
        }
        if (flags.hadPussyCunt) {
            text = text.replace(Regex("(?:گربه|پیشی)(?:\u200C?ها)?"), "واژن")
        }
        if (flags.hadHorny) {
            text = text.replace(Regex("شاخ\u200C?دار|شاخ(?:\u200C?ها)?"), "حشری و تحریک‌شده")
        }
        if (flags.hadAssButt) {
            text = text.replace(
                Regex("(?<=^|[\\s،؛.!؟])(?:الاغ|خر)(?:\u200C?ها)?(?=[\\s،؛.!؟]|$)"),
                "باسن",
            )
        }
        if (flags.hadAsshole) {
            text = text.replace(Regex("سوراخ\\s*(?:الاغ|خر|کون)"), "عوضی")
        }
        if (flags.hadBitch) {
            text = text.replace(Regex("سگ\\s*ماده"), "هرزه")
        }
        if (flags.hadTurnOn) {
            text = text.replace(Regex("روشن\\s*(ن?می)[\\s\u200C]?(?=کن)"), "تحریک $1\u200C")
            text = text.replace(Regex("روشن\\s*کرد"), "تحریک کرد")
            text = text.replace(Regex("روشن\\s*شو"), "تحریک شو")
            text = text.replace(Regex("روشن\\s*شد"), "تحریک شد")
            text = text.replace(Regex("(?<=^|[\\s،؛.!؟])روشن(?=[\\s،؛.!؟]|$)"), "تحریک‌شده")
        }
        if (flags.hadCheatOn) {
            text = text.replace("تقلب", "خیانت")
        }
        if (flags.hadMakeLove) {
            text = text.replace(Regex("عشق\\s*(?:بساز|می\u200C?ساز|ساخت)"), "عشقبازی")
        }
        if (flags.hadGetOff) {
            text = text.replace(Regex("پیاده\\s*(?:شو|می\u200C?شو|شد)"), "ارضا")
        }
        if (flags.hadHotPerson) {
            text = text.replace(Regex("(?<=^|[\\s،؛.!؟])داغ(?=[\\s،؛.!؟]|$)"), "جذاب و سکسی")
        }
        if (flags.hadFuckExclaim && !text.contains("لعنت") && !text.contains("گمشو") && !text.contains("غلط")) {
            text = "$text (لعنتی)"
        }

        // Replace any untranslated English terms left verbatim in the Persian string
        for ((pattern, persian) in leftoverEnglishToPersian) {
            if (pattern.containsMatchIn(text)) {
                text = pattern.replace(text, persian)
            }
        }

        return EnglishTextNormalizer.normalizePersianSubtitle(text)
    }
}
