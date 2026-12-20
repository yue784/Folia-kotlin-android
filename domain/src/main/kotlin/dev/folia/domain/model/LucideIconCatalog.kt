package dev.folia.domain.model

/**
 * 可用于主题 `lyricsIcons` 的 Lucide 图标名校验表（PascalCase）。
 *
 * 图标渲染由 app 层的 Lucide 图标资源消费；domain 只做「这个名字是不是合法图标」的判定，
 * 避免主题乐园把拼错的名字存进主题。未收录的名字一律按不合法处理，提示用户改正。
 */
object LucideIconCatalog {
    private val names: Set<String> = setOf(
        "Activity", "Airplay", "AlarmClock", "Album", "Anchor", "Aperture", "Apple", "Archive",
        "Armchair", "ArrowDown", "ArrowLeft", "ArrowRight", "ArrowUp", "Asterisk", "AtSign", "Atom",
        "Award", "Baby", "Backpack", "Badge", "Ban", "Banana", "Bandage", "Banknote", "Barcode",
        "Battery", "Beaker", "Bean", "Bear", "Bed", "Beef", "Beer", "Bell", "Bike", "Binary",
        "Bird", "Blend", "Blinds", "Bluetooth", "Bold", "Bolt", "Bomb", "Bone", "Book", "Bookmark",
        "Bot", "Box", "Brain", "BrickWall", "Briefcase", "Brush", "Bug", "Building", "Bus", "Cake",
        "Calculator", "Calendar", "Camera", "Candy", "Cannabis", "Car", "Carrot", "Castle", "Cat",
        "Cctv", "ChartLine", "ChartPie", "Check", "Cherry", "ChevronDown", "ChevronLeft",
        "ChevronRight", "ChevronUp", "Cigarette", "Circle", "CircuitBoard", "Citrus", "Clapperboard",
        "Clipboard", "Clock", "Cloud", "CloudLightning", "CloudMoon", "CloudRain", "CloudSnow",
        "CloudSun", "Clover", "Club", "Code", "Coffee", "Cog", "Coins", "Compass", "Component",
        "Computer", "Construction", "Contact", "Container", "Contrast", "Cookie", "CookingPot",
        "Copy", "Copyright", "Cpu", "CreditCard", "Croissant", "Crop", "Cross", "Crown", "Cuboid",
        "CupSoda", "Database", "Deer", "Delete", "Dessert", "Diamond", "Dice", "Disc", "Disc3",
        "Dna", "Dog", "DollarSign", "Door", "DoorOpen", "Download", "Drama", "Drone", "Droplet",
        "Drum", "Dumbbell", "Ear", "Earth", "Eclipse", "Egg", "Eye", "Feather", "Fence", "FerrisWheel",
        "Figma", "File", "Film", "Filter", "Fingerprint", "Fire", "Fish", "Flag", "Flame", "Flashlight",
        "FlaskConical", "Flower", "Flower2", "Focus", "Folder", "Footprints", "Forklift", "Frown",
        "Fuel", "Gamepad", "Gauge", "Gem", "Ghost", "Gift", "GlassWater", "Glasses", "Globe", "Grape",
        "Guitar", "Hammer", "Hand", "HandHeart", "Handshake", "HardDrive", "Hash", "Headphones",
        "Heart", "HeartHandshake", "HeartPulse", "Hexagon", "Highlighter", "History", "Home",
        "Hotel", "Hourglass", "House", "IceCream", "Image", "Infinity", "Info", "Key", "Keyboard",
        "KeyRound", "Lamp", "Landmark", "Laptop", "Laugh", "Layers", "Leaf", "Library", "LifeBuoy",
        "Lightbulb", "Link", "List", "Lock", "LogIn", "LogOut", "Lollipop", "Luggage", "Magnet",
        "Mail", "Map", "MapPin", "Martini", "Medal", "Megaphone", "Melon", "MemoryStick", "MessageCircle",
        "MessageSquare", "Mic", "Microphone", "Microwave", "Milestone", "Milk", "Minus", "Monitor",
        "Moon", "MoonStar", "Mountain", "MountainSnow", "Mouse", "Move", "Music", "Music2", "Music4",
        "Navigation", "Newspaper", "Notebook", "Nut", "Octagon", "Package", "Paintbrush", "Palette",
        "Panda", "Paperclip", "ParkingMeter", "PawPrint", "Pen", "Pencil", "Phone", "Piano", "Pickaxe",
        "PictureInPicture", "PiggyBank", "Pill", "Pin", "Pipette", "Pizza", "Plane", "Planet",
        "Play", "Plug", "Plus", "Pocket", "Podcast", "Pointer", "Popcorn", "Power", "Presentation",
        "Printer", "Projector", "Puzzle", "QrCode", "Quote", "Rabbit", "Radio", "Rainbow", "Rat",
        "Receipt", "Record", "Recycle", "RefreshCw", "Repeat", "Rocket", "Rose", "Router", "Rss",
        "Ruler", "Sailboat", "Salad", "Sandwich", "Satellite", "Scale", "School", "Scissors",
        "Scroll", "Search", "Send", "Server", "Settings", "Shapes", "Share", "Sheet", "Shell",
        "Shield", "Shirt", "ShoppingBag", "ShoppingCart", "Shovel", "ShowerHead", "Shuffle",
        "Signal", "Siren", "Skull", "SkullEmoji", "SlidersHorizontal", "Smartphone", "Smile",
        "Snail", "Snowflake", "Sofa", "Soup", "Sparkle", "Sparkles", "Speaker", "Spider", "Spiral",
        "Spline", "Split", "Sprout", "Square", "Squirrel", "Star", "Stethoscope", "Sticker",
        "Store", "Sun", "SunDim", "Sunrise", "Sunset", "Sword", "Syringe", "Tablet", "Tag",
        "Target", "Telescope", "Tent", "Terminal", "TestTube", "Thermometer", "Theater", "ThumbsUp",
        "Ticket", "Timer", "Tornado", "TowerControl", "Tractor", "TrafficCone", "Train", "TramFront",
        "Trash", "Trash2", "TreeDeciduous", "TreePine", "Trophy", "Truck", "Turtle", "Tv", "Umbrella",
        "Unlock", "Upload", "User", "Users", "Vegan", "VenetianMask", "Video", "Voicemail",
        "Volleyball", "Volume", "Wallet", "Watch", "Waves", "Webcam", "Wifi", "Wind", "Wine",
        "Wrench", "Zap", "Zodiac",
    )

    fun has(name: String): Boolean = names.contains(name.trim())

    fun all(): Set<String> = names
}
