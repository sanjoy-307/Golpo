package com.example.domain

data class CatalogItem(val id: String, val labelBn: String, val labelEn: String)

object Catalogs {
    val storyLengths = listOf(
        1f to "১ মিনিট",
        2f to "২ মিনিট",
        3f to "৩ মিনিট",
        5f to "৫ মিনিট"
    )

    val storyTypes = listOf(
        CatalogItem("funny", "মজার / কমেডি", "Funny"),
        CatalogItem("adventure", "অ্যাডভেঞ্চার", "Adventure"),
        CatalogItem("emotional", "আবেগপ্রবণ", "Emotional"),
        CatalogItem("educational", "শিক্ষামূলক", "Educational"),
        CatalogItem("mystery", "রহস্য", "Mystery"),
        CatalogItem("fantasy", "ফ্যান্টাসি", "Fantasy"),
        CatalogItem("moral", "নীতিকথা", "Moral Story"),
        CatalogItem("kids", "ছোটদের গল্প", "Kids"),
        CatalogItem("action", "অ্যাকশন", "Action"),
        CatalogItem("custom", "নিজের মতো", "Custom")
    )

    val productionFormats = listOf(
        CatalogItem("normal", "সাধারণ", "Normal"),
        CatalogItem("drama", "নাটক", "Drama"),
        CatalogItem("serial", "ধারাবাহিক", "Serial"),
        CatalogItem("robotic", "রোবটিক", "Robotic"),
        CatalogItem("cinematic_action", "সিনেম্যাটিক অ্যাকশন", "Cinematic Action"),
        CatalogItem("fantasy_adventure", "ফ্যান্টাসি অ্যাডভেঞ্চার", "Fantasy Adventure"),
        CatalogItem("comedy", "কমেডি", "Comedy"),
        CatalogItem("educational", "শিক্ষামূলক", "Educational"),
        CatalogItem("kids_cartoon", "ছোটদের কার্টুন", "Kids Cartoon"),
        CatalogItem("horror_mystery", "রহস্য / থ্রিলার", "Mystery / Horror")
    )

    val characterTypes = listOf(
        CatalogItem("human", "মানুষ", "Human"),
        CatalogItem("animal", "প্রাণী", "Animal"),
        CatalogItem("cartoon", "কার্টুন", "Cartoon"),
        CatalogItem("fantasy", "ফ্যান্টাসি", "Fantasy"),
        CatalogItem("mixed", "মিশ্র", "Mixed")
    )

    val languages = listOf("Bangla", "English", "Banglish", "Hindi", "Other")

    val voiceStyles = listOf(
        CatalogItem("auto", "AI নিজে ঠিক করবে", "Auto"),
        CatalogItem("male", "পুরুষ কণ্ঠ", "Male"),
        CatalogItem("female", "নারী কণ্ঠ", "Female"),
        CatalogItem("child", "শিশু কণ্ঠ", "Child"),
        CatalogItem("elder", "বয়স্ক কণ্ঠ", "Elder"),
        CatalogItem("funny", "মজার কণ্ঠ", "Funny"),
        CatalogItem("dramatic", "নাটকীয় কণ্ঠ", "Dramatic"),
        CatalogItem("custom", "কাস্টম", "Custom")
    )

    val visualStyles = listOf(
        CatalogItem("cartoon2d", "২D কার্টুন", "2D Cartoon"),
        CatalogItem("3d", "৩D অ্যানিমেশন", "3D Style"),
        CatalogItem("storybook", "গল্পের বই", "Storybook"),
        CatalogItem("anime", "অ্যানিমে স্টাইল", "Anime-inspired"),
        CatalogItem("kids", "কিউট কিডস", "Cute Kids"),
        CatalogItem("handdrawn", "হাতে আঁকা", "Hand-drawn"),
        CatalogItem("comic", "কমিক বুক", "Comic")
    )

    val endings = listOf(
        CatalogItem("ai_decide", "AI নিজে ঠিক করবে", "AI Decide"),
        CatalogItem("happy", "সুখের সমাপ্তি", "Happy"),
        CatalogItem("emotional", "আবেগঘন সমাপ্তি", "Emotional"),
        CatalogItem("funny", "মজার সমাপ্তি", "Funny"),
        CatalogItem("moral", "শিক্ষামূলক সমাপ্তি", "Moral"),
        CatalogItem("surprise", "অবাক করা সমাপ্তি", "Surprise")
    )

    val locations = listOf(
        CatalogItem("village", "গ্রামের উঠান", "Village"),
        CatalogItem("vroad", "গ্রামের রাস্তা", "Village Road"),
        CatalogItem("river", "নদীর ঘাট", "River"),
        CatalogItem("school", "স্কুল", "School"),
        CatalogItem("city", "শহর", "City"),
        CatalogItem("croad", "শহরের রাস্তা", "City Road"),
        CatalogItem("dhaka", "ঢাকা মেট্রো", "Dhaka Metro"),
        CatalogItem("traffic", "ঢাকার যানজট", "Traffic"),
        CatalogItem("sylhet", "সিলেট (চা-বাগান)", "Sylhet Tea Garden"),
        CatalogItem("coxs", "কক্সবাজার (সমুদ্র)", "Beach"),
        CatalogItem("sundarban", "সুন্দরবন / বন", "Forest"),
        CatalogItem("barishal", "বরিশালের খাল", "Canal"),
        CatalogItem("rajshahi", "রাজশাহী (আমবাগান)", "Mango Grove"),
        CatalogItem("tree", "বড় বটগাছের তলা", "Banyan Tree"),
        CatalogItem("porch", "ঘরের বারান্দা", "Home Porch"),
        CatalogItem("ctg", "চট্টগ্রাম (পাহাড় ও জাহাজ)", "Hill Port"),
        CatalogItem("bandarban", "বান্দরবান / পাহাড়", "Mountain"),
        CatalogItem("rangpur", "রংপুর / ধানখেত", "Paddy Field"),
        CatalogItem("mymen", "ময়মনসিংহ (সেতু ও নদী)", "Bridge River"),
        CatalogItem("room", "ঘরের ভেতর", "Home Interior"),
        CatalogItem("office", "অফিস", "Office"),
        CatalogItem("market", "বাজার", "Market"),
        CatalogItem("space", "মহাকাশ", "Space"),
        CatalogItem("fantasy", "রূপকথার রাজ্য", "Fantasy World"),
        CatalogItem("lab", "বিজ্ঞানাগার", "Science Lab"),
        CatalogItem("classroom", "শ্রেণিকক্ষ / প্রেজেন্টেশন", "Classroom"),
        CatalogItem("portal", "রহস্যময় দরজা", "Mysterious Portal"),
        CatalogItem("underground", "ভূগর্ভস্থ গুহা", "Underground Cavern"),
        CatalogItem("rooftop", "শহরের ছাদ", "Rooftop"),
        CatalogItem("observatory", "মানমন্দির / তারাঘর", "Observatory"),
        CatalogItem("desert", "মরুভূমি", "Desert"),
        CatalogItem("hospital", "হাসপাতাল", "Hospital"),
        CatalogItem("station", "রেলওয়ে স্টেশন", "Station"),
        CatalogItem("historical", "ঐতিহাসিক প্রাসাদ", "Historical"),
        CatalogItem("futuristic", "ভবিষ্যতের শহর", "Futuristic"),
        CatalogItem("kitchen", "রান্নাঘর", "Kitchen"),
        CatalogItem("library", "পাঠাগার / লাইব্রেরি", "Library"),
        CatalogItem("shop_in", "দোকানের ভেতর", "Shop Interior")
    )

    /** Single source of truth for enclosed indoor locations (outdoor rain/snow MUST never leak inside). */
    val indoorLocationIds: Set<String> = setOf(
        "room", "office", "lab", "classroom", "portal", "underground", "hospital", "kitchen", "library", "shop_in"
    )

    val moods = listOf(
        CatalogItem("morning", "সকাল", "Morning"),
        CatalogItem("dawn", "ভোর", "Dawn"),
        CatalogItem("noon", "দুপুর", "Noon"),
        CatalogItem("evening", "বিকেল", "Evening"),
        CatalogItem("sunset", "সূর্যাস্ত", "Sunset"),
        CatalogItem("night", "রাত", "Night"),
        CatalogItem("rain", "বৃষ্টি", "Rain"),
        CatalogItem("fog", "কুয়াশা", "Fog"),
        CatalogItem("snow", "তুষারপাত", "Snow")
    )

    val animations = listOf(
        CatalogItem("talk", "কথা বলছে", "Talk"),
        CatalogItem("stand", "দাঁড়িয়ে", "Stand"),
        CatalogItem("walk", "হাঁটছে", "Walk"),
        CatalogItem("run", "দৌড়াচ্ছে", "Run"),
        CatalogItem("ride", "সাইকেল/যানবাহনে চড়ছে", "Ride"),
        CatalogItem("jump", "লাফাচ্ছে", "Jump"),
        CatalogItem("wave", "হাত নাড়ছে", "Wave"),
        CatalogItem("smile", "হাসছে", "Smile"),
        CatalogItem("cry", "কাঁদছে", "Cry"),
        CatalogItem("angry", "রাগ", "Angry"),
        CatalogItem("surprise", "অবাক", "Surprise"),
        CatalogItem("react", "প্রতিক্রিয়া", "React"),
        CatalogItem("duck", "ঝুঁকে এড়ানো", "Duck"),
        CatalogItem("sit", "বসে আছে", "Sit"),
        CatalogItem("look", "তাকিয়ে আছে", "Look"),
        CatalogItem("turn", "ঘুরছে", "Turn"),
        CatalogItem("point", "ইশারা করছে", "Point"),
        CatalogItem("clap", "তালি দিচ্ছে", "Clap"),
        CatalogItem("dance", "নাচছে", "Dance"),
        CatalogItem("laugh", "হো হো করে হাসছে", "Laugh"),
        CatalogItem("write", "বোর্ডে লিখছে", "Write"),
        CatalogItem("read", "বই পড়ছে", "Read"),
        CatalogItem("pickup", "জিনিস তুলছে", "Pick Up"),
        CatalogItem("putdown", "জিনিস নামাচ্ছে", "Put Down"),
        CatalogItem("open_door", "দরজা খুলছে", "Open Door"),
        CatalogItem("close_door", "দরজা বন্ধ করছে", "Close Door"),
        CatalogItem("climb_stairs", "সিঁড়ি দিয়ে উঠছে", "Climb Stairs"),
        CatalogItem("climb_stairs_down", "সিঁড়ি দিয়ে নামছে", "Climb Stairs Down"),
        CatalogItem("stand_up", "উঠে দাঁড়াচ্ছে", "Stand Up"),
        CatalogItem("eat", "খাচ্ছে", "Eat"),
        CatalogItem("drive_car", "গাড়ি চালাচ্ছে", "Drive Car"),
        CatalogItem("ride_boat", "নৌকা চালাচ্ছে", "Ride Boat"),
        CatalogItem("ride_rickshaw", "রিকশায় যাচ্ছে", "Ride Rickshaw"),
        CatalogItem("ride_motorcycle", "মোটরসাইকেলে যাচ্ছে", "Ride Motorcycle"),
        CatalogItem("ride_bus", "বাসে যাচ্ছে", "Ride Bus"),
        CatalogItem("ride_truck", "ট্রাকে যাচ্ছে", "Ride Truck"),
        CatalogItem("ride_train", "ট্রেনে যাচ্ছে", "Ride Train"),
        CatalogItem("ride_launch", "লঞ্চ/স্টিমারে যাচ্ছে", "Ride Launch"),
        CatalogItem("ride_ship", "জাহাজে যাচ্ছে", "Ride Ship"),
        CatalogItem("ride_speedboat", "স্পিডবোটে যাচ্ছে", "Ride Speedboat"),
        CatalogItem("fly_airplane", "বিমানে উড়ছে", "Fly Airplane"),
        CatalogItem("fly_helicopter", "হেলিকপ্টারে উড়ছে", "Fly Helicopter"),
        CatalogItem("hold_lantern", "লণ্ঠন ধরছে", "Hold Lantern"),
        CatalogItem("hold_umbrella", "ছাতা ধরছে", "Hold Umbrella")
    )

    val cameraAngles = listOf(
        CatalogItem("wide", "ওয়াইড শট", "Wide Shot"),
        CatalogItem("establishing", "এস্টাবলিশিং শট", "Establishing Shot"),
        CatalogItem("medium", "মিডিয়াম শট", "Medium Shot"),
        CatalogItem("closeup", "ক্লোজ আপ", "Close Up"),
        CatalogItem("extreme_closeup", "এক্সট্রিম ক্লোজ আপ", "Extreme Close Up"),
        CatalogItem("top", "উপর থেকে", "Top View"),
        CatalogItem("side", "পাশ থেকে", "Side View"),
        CatalogItem("front", "সামনে থেকে", "Front View"),
        CatalogItem("front_track", "ফ্রন্ট ট্র্যাকিং", "Front Tracking"),
        CatalogItem("side_track", "সাইড ট্র্যাকিং", "Side Tracking"),
        CatalogItem("rear_track", "রিয়ার ট্র্যাকিং", "Rear Tracking"),
        CatalogItem("action", "অ্যাকশন শট", "Action Shot"),
        CatalogItem("low_angle", "লো অ্যাঙ্গেল (বীরোচিত)", "Low Angle"),
        CatalogItem("high_angle", "হাই অ্যাঙ্গেল", "High Angle"),
        CatalogItem("aerial", "এরিয়াল / আকাশ দৃশ্য", "Aerial Shot")
    )

    val cameraMovements = listOf(
        CatalogItem("static", "স্থির", "Static"),
        CatalogItem("zoom_in", "জুম ইন", "Zoom In"),
        CatalogItem("zoom_out", "জুম আউট", "Zoom Out"),
        CatalogItem("pan_left", "বামে প্যান", "Pan Left"),
        CatalogItem("pan_right", "ডানে প্যান", "Pan Right"),
        CatalogItem("tracking", "ট্র্যাকিং", "Tracking"),
        CatalogItem("follow", "ফলো ক্যামেরা", "Follow"),
        CatalogItem("dolly_in", "ডলি ইন", "Dolly In"),
        CatalogItem("dolly_out", "ডলি আউট", "Dolly Out"),
        CatalogItem("tilt_up", "টিল্ট আপ", "Tilt Up"),
        CatalogItem("tilt_down", "টিল্ট ডাউন", "Tilt Down"),
        CatalogItem("orbit", "অরবিট", "Orbit")
    )

    val lightingOptions = listOf(
        CatalogItem("natural", "স্বাভাবিক আলো", "Natural"),
        CatalogItem("golden", "সোনালি আলো", "Golden Hour"),
        CatalogItem("dramatic", "নাটকীয় আলো", "Dramatic"),
        CatalogItem("cool", "শীতল আলো", "Cool Tone"),
        CatalogItem("night_glow", "রাতের আভা", "Night Glow"),
        CatalogItem("soft", "কোমল আলো", "Soft Daylight")
    )

    val emotions = listOf(
        CatalogItem("neutral", "স্বাভাবিক", "Neutral"),
        CatalogItem("happy", "খুশি", "Happy"),
        CatalogItem("sad", "দুঃখিত", "Sad"),
        CatalogItem("angry", "রাগান্বিত", "Angry"),
        CatalogItem("surprise", "অবাক", "Surprised"),
        CatalogItem("scared", "ভীত", "Scared"),
        CatalogItem("fear", "ভয়", "Fear"),
        CatalogItem("excited", "উচ্ছ্বসিত", "Excited"),
        CatalogItem("nervous", "নার্ভাস", "Nervous"),
        CatalogItem("confused", "বিভ্রান্ত", "Confused"),
        CatalogItem("funny", "মজার", "Funny"),
        CatalogItem("serious", "গম্ভীর", "Serious"),
        CatalogItem("calm", "শান্ত", "Calm"),
        CatalogItem("emotional", "আবেগঘন", "Emotional"),
        CatalogItem("whisper", "ফিসফিস", "Whisper"),
        CatalogItem("shouting", "চিৎকার", "Shouting"),
        CatalogItem("crying", "কান্নারত", "Crying"),
        CatalogItem("laughing", "হাসিরত", "Laughing")
    )

    val transitions = listOf(
        CatalogItem("none", "নেই", "None"),
        CatalogItem("fade", "ফেড", "Fade"),
        CatalogItem("slide", "স্লাইড", "Slide"),
        CatalogItem("zoom", "জুম", "Zoom"),
        CatalogItem("crossfade", "ক্রসফেড", "Crossfade")
    )

    val filters = listOf(
        CatalogItem("none", "স্বাভাবিক", "None"),
        CatalogItem("warm", "উষ্ণ রং", "Warm"),
        CatalogItem("cool", "শীতল রং", "Cool"),
        CatalogItem("vintage", "পুরনো", "Vintage"),
        CatalogItem("vivid", "উজ্জ্বল", "Vivid"),
        CatalogItem("bw", "সাদা-কালো", "Black & White")
    )

    val hairStyles = listOf(
        CatalogItem("short", "ছোট চুল", "Short"),
        CatalogItem("long", "লম্বা চুল", "Long"),
        CatalogItem("bun", "খোঁপা", "Bun"),
        CatalogItem("curly", "কোঁকড়া", "Curly"),
        CatalogItem("cap", "টুপি", "Cap"),
        CatalogItem("hijab", "হিজাব", "Hijab"),
        CatalogItem("bald", "টাকলা", "Bald")
    )

    val outfits = listOf(
        CatalogItem("casual", "সাধারণ জামা", "Casual"),
        CatalogItem("saree", "শাড়ি", "Saree"),
        CatalogItem("lungi", "লুঙ্গি ও শার্ট", "Lungi"),
        CatalogItem("panjabi", "পাঞ্জাবি", "Panjabi"),
        CatalogItem("burqa", "বোরকা", "Burqa"),
        CatalogItem("frock", "ফ্রক", "Frock"),
        CatalogItem("suit", "সুট/ইউনিফর্ম", "Suit")
    )

    val handItems = listOf(
        CatalogItem("none", "কিছু নেই", "None"),
        CatalogItem("phone", "মোবাইল", "Phone"),
        CatalogItem("bag", "ব্যাগ", "Bag"),
        CatalogItem("stick", "লাঠি", "Stick"),
        CatalogItem("book", "বই", "Book"),
        CatalogItem("umbrella", "ছাতা", "Umbrella")
    )

    val props = listOf(
        CatalogItem("mosque", "মসজিদ", "Mosque"),
        CatalogItem("well", "কুয়া", "Well"),
        CatalogItem("tea", "চায়ের দোকান", "Tea Stall"),
        CatalogItem("cow", "গরু", "Cow"),
        CatalogItem("goat", "ছাগল", "Goat"),
        CatalogItem("hen", "মুরগি", "Hen"),
        CatalogItem("boat", "নৌকা", "Boat"),
        CatalogItem("rickshaw", "রিকশা", "Rickshaw"),
        CatalogItem("tube", "টিউবওয়েল", "Tubewell"),
        CatalogItem("chair", "চেয়ার", "Chair"),
        CatalogItem("table", "টেবিল", "Table"),
        CatalogItem("plant", "গাছের টব", "Plant"),
        CatalogItem("cake", "জন্মদিনের কেক", "Birthday Cake"),
        CatalogItem("balloon", "বেলুন", "Balloons"),
        CatalogItem("gift", "উপহার", "Gift Box"),
        CatalogItem("football", "ফুটবল", "Football"),
        CatalogItem("door_mystery", "রহস্যময় দরজা", "Mysterious Door"),
        CatalogItem("key_glow", "জ্বলন্ত চাবি", "Glowing Key"),
        CatalogItem("book_magic", "জাদুর বই", "Magic Book"),
        CatalogItem("telescope", "টেলিস্কোপ", "Telescope"),
        CatalogItem("lantern", "লণ্ঠন", "Lantern"),
        CatalogItem("compass", "কম্পাস", "Compass"),
        CatalogItem("energy_beam", "এনার্জি বিম", "Energy Beam"),
        CatalogItem("energy_shield", "হেক্সাগন শিল্ড", "Energy Shield"),
        CatalogItem("shockwave", "শকওয়েভ", "Shockwave"),
        CatalogItem("portal_vortex", "পোর্টাল ভর্টেক্স", "Portal Vortex"),
        CatalogItem("red_eruption", "লাল এনার্জি উদ্‌গিরণ", "Red Eruption"),
        CatalogItem("smoke_plume", "ধোঁয়ার মেঘ", "Smoke Plume"),
        CatalogItem("lightning", "বজ্রপাত", "Lightning")
    )

    val sceneRoles = listOf(
        CatalogItem("story", "মূল দৃশ্য", "Story Scene"),
        CatalogItem("hook", "হুক / আকর্ষণীয় শুরু", "Hook Open"),
        CatalogItem("flashback", "ফ্ল্যাশব্যাক", "Flashback"),
        CatalogItem("narration", "বর্ণনা-ভিত্তিক", "Narration"),
        CatalogItem("educational_board", "তথ্য বোর্ড", "Educational Board"),
        CatalogItem("comparison", "তুলনা দৃশ্য", "Comparison"),
        CatalogItem("cutaway", "ভেতরের চিত্র", "Cutaway"),
        CatalogItem("mystery_clue", "রহস্যের সূত্র", "Mystery Clue"),
        CatalogItem("parallel", "সমান্তরাল ঘটনা", "Parallel Event"),
        CatalogItem("cliffhanger", "রহস্যময় সমাপ্তি / পরের পর্ব", "Cliffhanger")
    )

    val narrativeStructures = listOf(
        CatalogItem("auto", "AI নিজে ঠিক করবে", "Auto"),
        CatalogItem("linear", "সরল ধারাবাহিক", "Linear"),
        CatalogItem("hook_flashback", "হুক → ফ্ল্যাশব্যাক", "Hook & Flashback"),
        CatalogItem("mystery_reveal", "রহস্য → সূত্র → সমাধান", "Mystery Reveal"),
        CatalogItem("problem_solution_chain", "সমস্যা → কারণ → সমাধান", "Problem-Solution Chain"),
        CatalogItem("parallel", "সমান্তরাল দুই কাহিনি", "Parallel Arcs"),
        CatalogItem("episodic_cliffhanger", "পর্বভিত্তিক সাসপেন্স", "Episodic Cliffhanger")
    )

    val storytellerModes = listOf(
        CatalogItem("auto", "মিশ্র ও স্বাভাবিক", "Auto"),
        CatalogItem("dialogue", "সংলাপ-ভিত্তিক", "Dialogue"),
        CatalogItem("narration", "বর্ণনা-ভিত্তিক", "Narration"),
        CatalogItem("mixed", "সংলাপ + বর্ণনা", "Mixed"),
        CatalogItem("visual_silent", "শুধু দৃশ্য (সংলাপহীন)", "Visual Storytelling"),
        CatalogItem("educational", "শিক্ষামূলক ব্যাখ্যা", "Educational Explainer")
    )

    val sfxList = listOf(
        CatalogItem("none", "নেই", "None"),
        CatalogItem("boing", "বয়ং", "Boing"),
        CatalogItem("chime", "ঘণ্টা", "Chime"),
        CatalogItem("boom", "ধুম", "Boom"),
        CatalogItem("whoosh", "হুশ", "Whoosh"),
        CatalogItem("pop", "পপ", "Pop"),
        CatalogItem("ding", "ডিং", "Ding"),
        CatalogItem("horn", "হর্ন", "Horn"),
        CatalogItem("zap", "জ্যাপ", "Zap"),
        CatalogItem("sad", "দুঃখের সুর", "Sad"),
        CatalogItem("door", "দরজায় টোকা", "Door"),
        CatalogItem("footsteps", "পায়ের শব্দ", "Footsteps"),
        CatalogItem("clap", "হাততালি", "Clap"),
        CatalogItem("explosion", "বিস্ফোরণ", "Explosion"),
        CatalogItem("bell", "বেল", "Bell"),
        CatalogItem("phone", "ফোন রিং", "Phone"),
        CatalogItem("vehicle", "গাড়ির ইঞ্জিন", "Vehicle"),
        CatalogItem("water", "পানির ছলাৎ", "Water"),
        CatalogItem("magic", "জাদুর ঝংকার", "Magic"),
        CatalogItem("impact", "আঘাত", "Impact"),
        CatalogItem("creature_roar", "দানবের গর্জন", "Creature Roar"),
        CatalogItem("energy_vfx", "এনার্জি বিম", "Energy VFX"),
        CatalogItem("thunder", "বজ্রপাত", "Thunder")
    )

    val bgmMoods = listOf(
        CatalogItem("none", "নেই", "None"),
        CatalogItem("calm", "শান্ত", "Calm"),
        CatalogItem("fun", "মজার", "Fun"),
        CatalogItem("sad", "দুঃখের", "Sad"),
        CatalogItem("folk", "লোকগীতির ধাঁচ", "Folk"),
        CatalogItem("thrill", "রহস্যময়", "Thrill")
    )

    val ambientSounds = listOf(
        CatalogItem("none", "নেই", "None"),
        CatalogItem("birds", "পাখির ডাক", "Birds"),
        CatalogItem("rain", "বৃষ্টির শব্দ", "Rain"),
        CatalogItem("river", "নদীর স্রোত", "River"),
        CatalogItem("city", "শহরের কোলাহল", "City"),
        CatalogItem("wind", "বাতাস", "Wind"),
        CatalogItem("forest", "বনের পরিবেশ", "Forest"),
        CatalogItem("crowd", "জনসমাগম", "Crowd"),
        CatalogItem("room", "ঘরের আবহ", "Room Tone"),
        CatalogItem("school", "শ্রেণিকক্ষের আবহ", "School"),
        CatalogItem("night", "রাতের পরিবেশ", "Night"),
        CatalogItem("nature", "প্রকৃতি", "Nature")
    )

    val skinSwatches = listOf(
        "#FDE0C8", "#F1C27D", "#E0AC82", "#C68642", "#A0643C", "#7A4A2A", "#5A3A22"
    )

    val stickerChoices = listOf(
        "😀", "😂", "😍", "😢", "😡", "😮", "👍", "❤️", "⭐", "🔥", "🎉", "🌧️", "☀️", "📚", "💡", "🌸"
    )

    val pipelineSteps = listOf(
        "ধারণা ও প্লট তৈরি",
        "পূর্ণাঙ্গ গল্প রচনা",
        "চরিত্র ও প্রোফাইল তৈরি",
        "সামঞ্জস্য শিট তৈরি",
        "দৃশ্য (Scene) বিভাজন",
        "ব্যাকগ্রাউন্ড ও আবহাওয়া",
        "সংলাপ ও ভয়েস পরিকল্পনা",
        "ক্যামেরা ও অ্যানিমেশন",
        "সময় ও মিউজিক/SFX পরিকল্পনা"
    )

    val readyCharacters: List<CharacterProfile> = listOf(
        CharacterProfile(
            id = "preset_hashem", name = "হাশেম দাদু", age = 68, gender = "male",
            species = "human", personality = "জ্ঞানী ও স্নেহশীল", hairStyle = "cap",
            hairColorHex = "#CCCCCC", skinColorHex = "#C68642", outfitType = "panjabi",
            shirtColorHex = "#FFFFFF", pantsColorHex = "#F0F0F0",
            accessories = listOf("glasses", "mustache", "beard"), handItem = "stick",
            voiceType = "elder", voicePitch = 0.82f, voiceSpeed = 0.9f,
            description = "গ্রামের সম্মানিত ও স্নেহময় দাদু"
        ),
        CharacterProfile(
            id = "preset_moyna", name = "ময়না", age = 9, gender = "child",
            species = "cartoon", personality = "কৌতূহলী ও চঞ্চল", bodyType = 0.9f,
            heightScale = 0.78f, hairStyle = "long", skinColorHex = "#E0AC82",
            outfitType = "frock", shirtColorHex = "#E05263", pantsColorHex = "#2B3A67",
            voiceType = "child", voicePitch = 1.32f, voiceSpeed = 1.05f,
            description = "হাসিখুশি ও বুদ্ধিমতী ছোট্ট মেয়ে"
        ),
        CharacterProfile(
            id = "preset_raju", name = "রাজু", age = 11, gender = "child",
            species = "cartoon", personality = "সাহসী ও মজার", bodyType = 0.95f,
            heightScale = 0.8f, hairStyle = "short", skinColorHex = "#D49B6A",
            outfitType = "casual", shirtColorHex = "#2F7ED8", pantsColorHex = "#2C3E50",
            handItem = "book", voiceType = "child", voicePitch = 1.25f, voiceSpeed = 1.02f,
            description = "স্কুলের উৎসাহী ও বন্ধুভাবাপন্ন ছেলে"
        ),
        CharacterProfile(
            id = "preset_maa", name = "মা", age = 35, gender = "female",
            species = "human", personality = "মমতাময়ী ও ধৈর্যশীল", hairStyle = "bun",
            skinColorHex = "#E0AC82", outfitType = "saree",
            shirtColorHex = "#C0392B", pantsColorHex = "#B03025",
            voiceType = "female", voicePitch = 1.12f, voiceSpeed = 0.98f,
            description = "পরিবারের যত্নশীল ও ভালোবাসাময়ী মা"
        ),
        CharacterProfile(
            id = "preset_baba", name = "বাবা", age = 40, gender = "male",
            species = "human", personality = "পরিশ্রমী ও শান্ত", hairStyle = "short",
            skinColorHex = "#C68642", outfitType = "casual",
            shirtColorHex = "#2F5D8A", pantsColorHex = "#2D3436",
            accessories = listOf("mustache"), voiceType = "male", voicePitch = 0.95f,
            description = "দায়িত্বশীল ও সৎ পিতা"
        ),
        CharacterProfile(
            id = "preset_krishok", name = "কৃষক", age = 45, gender = "male",
            species = "human", personality = "সৎ ও কঠোর পরিশ্রমী", hairStyle = "cap",
            skinColorHex = "#B9825A", outfitType = "lungi",
            shirtColorHex = "#C9B27C", pantsColorHex = "#4E6E58",
            accessories = listOf("mustache"), voiceType = "male", voicePitch = 0.9f,
            description = "সবুজ মাঠের পরিশ্রমী কৃষক"
        ),
        CharacterProfile(
            id = "preset_shikkhok", name = "শিক্ষক", age = 42, gender = "male",
            species = "human", personality = "বিজ্ঞ ও অনুপ্রেরণাদায়ী", hairStyle = "short",
            skinColorHex = "#D49B6A", outfitType = "panjabi",
            shirtColorHex = "#2F5D8A", pantsColorHex = "#333333",
            accessories = listOf("glasses", "mustache"), handItem = "book",
            voiceType = "male", voicePitch = 0.94f, voiceSpeed = 0.95f,
            description = "বিদ্যালয়ের প্রিয় শিক্ষক"
        ),
        CharacterProfile(
            id = "preset_shikhika", name = "শিক্ষিকা", age = 32, gender = "female",
            species = "human", personality = "নম্র ও যত্নশীল", hairStyle = "long",
            skinColorHex = "#E0AC82", outfitType = "saree",
            shirtColorHex = "#8E44AD", pantsColorHex = "#6C3483",
            accessories = listOf("glasses"), handItem = "book",
            voiceType = "female", voicePitch = 1.1f,
            description = "বিদ্যালয়ের স্নেহময়ী শিক্ষিকা"
        ),
        CharacterProfile(
            id = "preset_daktar", name = "ডাক্তার", age = 38, gender = "male",
            species = "human", personality = "সহানুভূতিশীল ও দক্ষ", hairStyle = "short",
            skinColorHex = "#E0AC82", outfitType = "suit",
            shirtColorHex = "#FFFFFF", pantsColorHex = "#3B4A6B",
            accessories = listOf("glasses"), voiceType = "male",
            description = "সাদা অ্যাপ্রোন পরা চিকিৎসক"
        ),
        CharacterProfile(
            id = "preset_narrator", name = "ঘোষক", age = 36, gender = "male",
            species = "human", personality = "স্পষ্ট ও আকর্ষণীয় বাচনভঙ্গি", hairStyle = "short",
            skinColorHex = "#E0AC82", outfitType = "suit",
            shirtColorHex = "#2C3E50", pantsColorHex = "#1A252F",
            accessories = listOf("glasses"), voiceType = "dramatic",
            description = "গল্পের বর্ণনাকারী"
        ),
        CharacterProfile(
            id = "preset_fox", name = "চালাক শিয়াল", age = 5, gender = "male",
            species = "animal", personality = "চতুর ও মজার", bodyType = 0.95f,
            heightScale = 0.72f, hairStyle = "short", hairColorHex = "#D35400",
            skinColorHex = "#E67E22", outfitType = "casual",
            shirtColorHex = "#D35400", pantsColorHex = "#8E3A00",
            voiceType = "funny", voicePitch = 1.2f,
            description = "বনের চালাক ও চটপটে শিয়াল"
        ),
        CharacterProfile(
            id = "preset_bunny", name = "খরগোশ ছানা", age = 4, gender = "child",
            species = "animal", personality = "মিষ্টি ও ভদ্র", bodyType = 0.9f,
            heightScale = 0.68f, hairStyle = "short", hairColorHex = "#F5F5F5",
            skinColorHex = "#FFF3EB", outfitType = "casual",
            shirtColorHex = "#FF8A9B", pantsColorHex = "#F5F5F5",
            voiceType = "child", voicePitch = 1.38f,
            description = "সাদা লোমশ আর লম্বা কানের খরগোশ"
        ),
        CharacterProfile(
            id = "preset_wizard", name = "জাদুকর", age = 75, gender = "male",
            species = "fantasy", personality = "রহস্যময় ও দয়ালু", hairStyle = "long",
            hairColorHex = "#EAEAEA", skinColorHex = "#D7B49E", outfitType = "panjabi",
            shirtColorHex = "#4834D4", pantsColorHex = "#2B2560",
            accessories = listOf("beard", "mustache"), handItem = "stick",
            voiceType = "elder", voicePitch = 0.78f,
            description = "রূপকথার রাজ্যের দয়ালু জাদুকর"
        )
    )

    fun locationLabel(id: String): String =
        locations.firstOrNull { it.id == id }?.labelBn ?: id

    fun moodLabel(id: String): String =
        moods.firstOrNull { it.id == id }?.labelBn ?: id

    fun animationLabel(id: String): String =
        animations.firstOrNull { it.id == id }?.labelBn ?: id

    fun cameraAngleLabel(id: String): String =
        cameraAngles.firstOrNull { it.id == id }?.labelBn ?: id

    fun cameraMovementLabel(id: String): String =
        cameraMovements.firstOrNull { it.id == id }?.labelBn ?: id

    fun visualStyleLabel(id: String): String =
        visualStyles.firstOrNull { it.id == id }?.labelBn ?: id

    fun lightingLabel(id: String): String =
        lightingOptions.firstOrNull { it.id == id }?.labelBn ?: id

    fun productionFormatLabel(id: String): String =
        productionFormats.firstOrNull { it.id == id }?.labelBn ?: id
}
