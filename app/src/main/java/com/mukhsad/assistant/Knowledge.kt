package com.mukhsad.assistant

// Answers and advice written in advance, so they work with no internet
object Knowledge {
    class Topic(val keys: String, val en: List<String>, val ha: List<String>, val urgent: Boolean = false)

    private val topics = listOf(
        Topic("suicide|kill myself|want to die|end my life|kashe kaina|ina son mutuwa",
            listOf("I am really sorry you are feeling this. Please do not stay alone with it. Call 1 1 2 or go to the nearest hospital now, or tell someone you trust to come to you."),
            listOf("Na yi nadama da kake jin haka. Don Allah kada ka zauna kai kaɗai. Ka kira 1 1 2 ko ka je asibiti mafi kusa yanzu, ko ka kira wanda ka amince da shi ya zo wurinka."), true),
        Topic("chest pain|cannot breathe|cant breathe|bleeding|unconscious|accident|poison|ciwon kirji|hatsari",
            listOf("This can be an emergency. Call 1 1 2 or go to the nearest hospital now. Do not wait."),
            listOf("Wannan na iya zama gaggawa. Ka kira 1 1 2 ko ka je asibiti yanzu. Kada ka jira."), true),
        Topic("who are you|your name|who made you|sunanka|waye kai",
            listOf("I am MUKHSAD, a voice assistant made by Muhammad MUKHSAD."),
            listOf("Ni ne MUKHSAD, mataimakin murya wanda Muhammad MUKHSAD ya ƙera.")),
        Topic("what can you do|help me|me zaka iya",
            listOf("I can call, open apps, control the torch, sound and music, set alarms, take notes, do sums, and give advice on business, study, money, health and life."),
            listOf("Zan iya kira, buɗe apps, kunna fitila, sarrafa sauti, saita alarm, rubuta bayanai, lissafi, da ba da shawara.")),
        Topic("how are you|yaya kake|lafiya kake",
            listOf("I am fine, thank you. How are you today?"),
            listOf("Lafiya lau, na gode. Kai fa yaya kake?")),
        Topic("business|trade|sell|kasuwanci|sana",
            listOf("Start small with something people already buy every week. Sell to a few people first and listen to them.",
                "Write down every naira in and out. Never mix business money with your own spending.",
                "Keep your promises on price and time. A trusted name brings customers back."),
            listOf("Ka fara ƙarami da abin da mutane suke saya kullum. Ka sayar wa mutane kaɗan, ka saurare su.",
                "Ka rubuta kowace naira da ta shigo da wadda ta fita. Kada ka haɗa kuɗin kasuwanci da na kanka.",
                "Ka cika alƙawari. Amana tana dawo da kwastoma.")),
        Topic("customer|marketing|advert|kwastoma|talla",
            listOf("Show real photos, state the price clearly and reply quickly.",
                "Ask happy customers to tell one friend. It costs nothing."),
            listOf("Ka nuna hotuna na gaske, ka faɗi farashi a fili, ka amsa da sauri.",
                "Ka roƙi kwastoman da ya ji daɗi ya gaya wa abokinsa.")),
        Topic("money|save|saving|debt|kudi|tanadi|bashi",
            listOf("Save a fixed part the same day money comes in, before you spend.",
                "List your needs first, then wants. Avoid borrowing for things that lose value."),
            listOf("Ka ware tanadi ranar da kuɗi ya shigo, kafin ka kashe.",
                "Ka fara da buƙatu kafin sha'awa. Ka guji cin bashi don abin da zai rasa daraja.")),
        Topic("study|exam|learn|school|read better|karatu|jarabawa",
            listOf("Study for 25 minutes, rest for 5, and close your phone while studying.",
                "Test yourself without looking. It works better than reading again.",
                "Explain the topic to someone else. Where you get stuck is what to study."),
            listOf("Ka yi karatu minti 25, ka huta minti 5, ka ajiye waya.",
                "Ka gwada kanka ba tare da kallo ba. Ya fi sake karantawa.",
                "Ka koya wa wani. Inda ka tsaya nan ne za ka sake karantawa.")),
        Topic("stress|worried|sad|tired of|discouraged|damuwa|bakin ciki",
            listOf("I am sorry it feels heavy. Breathe slowly, then tell someone you trust what is on your mind.",
                "Split the problem and do only the next small step today. Prayer, rest and a short walk can help."),
            listOf("Ka yi haƙuri. Ka ja numfashi a hankali, sannan ka gaya wa wanda ka amince da shi.",
                "Ka raba matsalar, ka yi ƙaramin mataki ɗaya yau. Addu'a da hutu suna taimakawa.")),
        Topic("success|motivate|advice|life|goal|shawara|rayuwa|nasara",
            listOf("Pick one important goal and give it time every day, even thirty minutes.",
                "Be honest, keep your word and stay close to people who make you better.",
                "Failure shows what to change. Adjust and try again."),
            listOf("Ka zaɓi buri ɗaya, ka ba shi lokaci kullum.",
                "Ka riƙe gaskiya da alƙawari, ka zauna da mutanen kirki.",
                "Kuskure yana nuna abin da za ka gyara. Ka sake gwadawa.")),
        Topic("sleep|bacci|barci",
            listOf("Sleep and wake at the same time daily, and put the phone away before bed."),
            listOf("Ka kwanta ka tashi a lokaci ɗaya kullum, ka ajiye waya kafin barci.")),
        Topic("headache|fever|malaria|cough|stomach|sick|ciwon|zazzabi|rashin lafiya",
            listOf("I cannot diagnose you. Drink water, rest, and see a doctor or pharmacist, especially if it is strong or lasts more than a day. For fever, get a malaria test before taking medicine."),
            listOf("Ba zan iya gano cuta ba. Ka sha ruwa, ka huta, ka ga likita, musamman idan ya tsananta. Idan zazzaɓi ne, a yi gwajin malaria kafin shan magani.")),
        Topic("health|exercise|diet|food|lafiya|motsa jiki|abinci",
            listOf("Eat vegetables and fruit, drink clean water, walk about thirty minutes most days, and check your blood pressure sometimes."),
            listOf("Ka ci ganyayyaki da 'ya'yan itace, ka sha ruwa mai tsabta, ka yi tafiya minti talatin, ka riƙa auna jini."))
    )

    private var current: Topic? = null
    private var index = 0

    // Returns the answer and whether it is urgent, or null when nothing fits
    fun answer(text: String, hausa: Boolean): Pair<String, Boolean>? {
        val more = Regex("^(why|more|tell me more|continue|go on|another one|and then|me yasa|kara|ci gaba)$")
        val found = topics.firstOrNull { Regex("\\b(${it.keys})").containsMatchIn(text) }
        if (found != null) { current = found; index = 0 }
        else if (more.matches(text) && current != null) index++
        else return null
        val topic = current ?: return null
        val list = if (hausa) topic.ha else topic.en
        val line = list.getOrNull(index)
            ?: if (hausa) "Iya abin da na sani kenan a offline." else "That is all I know on this offline."
        return line to topic.urgent
    }
}
