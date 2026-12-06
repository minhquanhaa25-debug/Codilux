package com.example.bookreader.search.vi

import com.example.bookreader.data.TextNormalizer

/**
 * Chỉ mục tác phẩm văn học Việt + bản dịch — dữ liệu tĩnh, không gọi endpoint.
 *
 * Với mỗi tác phẩm giữ mọi tên gọi (tựa Việt, tựa gốc, bản dịch) để:
 *  - không loại bản dịch đúng chỉ vì tiêu đề khác ngôn ngữ ("Đồi gió hú" vẫn
 *    giữ "Wuthering Heights");
 *  - mở rộng truy vấn cho nguồn quốc tế (SE/OL/IA nhận tên tiếng Anh khi người
 *    dùng gõ tựa tiếng Việt).
 *
 * Danh sách là tuyển chọn các tác phẩm kinh điển có tên dịch đã được xác lập;
 * thêm mục mới bằng cách bổ sung [Work] vào [WORKS]. Không bịa tên dịch chưa
 * kiểm chứng.
 */
object VietnameseWorkIndex {

    data class Work(
        val id: String,
        /** Tựa tiếng Việt (dạng đọc được). */
        val titleVi: String,
        /** Tên thay thế tiếng Việt / tựa khác (ví dụ "Đoạn trường tân thanh"). */
        val aliases: List<String> = emptyList(),
        /** Tên tiếng Anh / ngoại ngữ của cùng tác phẩm. */
        val englishNames: List<String> = emptyList(),
        /** Tác giả (để probe theo tác giả / xác thực kết quả). */
        val author: String = ""
    )

    private val WORKS: List<Work> = listOf(
        // ── Văn học Việt Nam kinh điển ────────────────────────────────
        Work(
            "truyen-kieu", "Truyện Kiều",
            aliases = listOf(
                "Đoạn trường tân thanh",
                "Kim Vân Kiều truyện",
                // Tên thông dụng đầy đủ và rút gọn; Wikisource vi đặt trang là
                // "Truyện Kiều" nên gõ "Kim Vân Kiều" phải tìm được bản gốc.
                "Kim Vân Kiều"
            ),
            englishNames = listOf("The Tale of Kieu"),
            author = "Nguyễn Du"
        ),
        Work(
            "so-do", "Số đỏ",
            englishNames = listOf("Dumb Luck"),
            author = "Vũ Trọng Phụng"
        ),
        Work(
            "tat-den", "Tắt đèn",
            englishNames = listOf("When the Light Goes Out", "When the Light Is Out"),
            author = "Ngô Tất Tố"
        ),
        Work("chi-pheo", "Chí Phèo", author = "Nam Cao"),
        Work("lao-hac", "Lão Hạc", author = "Nam Cao"),
        Work(
            "de-men-phieu-luu-ky", "Dế Mèn phiêu lưu ký",
            aliases = listOf("Cuộc phiêu lưu của Dế Mèn"),
            englishNames = listOf("Diary of a Cricket"),
            author = "Tô Hoài"
        ),
        Work("vo-nhat", "Vợ nhặt", author = "Kim Lân"),
        Work("dat-rung-phuong-nam", "Đất rừng phương Nam", author = "Đoàn Giỏi"),
        Work("hai-dua-tre", "Hai đứa trẻ", author = "Thạch Lam"),
        Work("gio-dau-mua", "Gió đầu mùa", author = "Thạch Lam"),
        Work(
            "nhat-ky-trong-tu", "Nhật ký trong tù",
            englishNames = listOf("Prison Diary", "Prison Notes"),
            author = "Hồ Chí Minh"
        ),
        Work("giong-to", "Giông tố", author = "Vũ Trọng Phụng"),
        Work("vu-trung-tuy-but", "Vũ trung tùy bút", author = "Phạm Đình Hổ"),
        Work("que-noi", "Quê nội", author = "Võ Quảng"),
        Work("rung-xa-nu", "Rừng xà nu", author = "Nguyễn Trung Thành"),

        // ── Tác phẩm thế giới — tên dịch tiếng Việt thông dụng ─────────
        Work(
            "doi-gio-hu", "Đồi gió hú",
            englishNames = listOf("Wuthering Heights"),
            author = "Emily Brontë"
        ),
        Work("jane-eyre", "Jane Eyre", englishNames = listOf("Jane Eyre"), author = "Charlotte Brontë"),
        Work(
            "kieu-hanh-va-dinh-kien", "Kiêu hãnh và định kiến",
            englishNames = listOf("Pride and Prejudice"),
            author = "Jane Austen"
        ),
        Work(
            "toi-ac-va-hinh-phat", "Tội ác và hình phạt",
            englishNames = listOf("Crime and Punishment"),
            author = "Fyodor Dostoevsky"
        ),
        Work(
            "anh-em-nha-karamazov", "Anh em nhà Karamazov",
            englishNames = listOf("The Brothers Karamazov"),
            author = "Fyodor Dostoevsky"
        ),
        Work(
            "chien-tranh-va-hoa-binh", "Chiến tranh và hòa bình",
            englishNames = listOf("War and Peace"),
            author = "Leo Tolstoy"
        ),
        Work(
            "anna-karenina", "Anna Karenina",
            aliases = listOf("An-na Ka-rê-ni-na"),
            englishNames = listOf("Anna Karenina"),
            author = "Leo Tolstoy"
        ),
        Work(
            "nhung-nguoi-khon-kho", "Những người khốn khổ",
            englishNames = listOf("Les Misérables"),
            author = "Victor Hugo"
        ),
        Work(
            "nha-tho-duc-ba", "Nhà thờ Đức Bà",
            englishNames = listOf("The Hunchback of Notre-Dame"),
            author = "Victor Hugo"
        ),
        Work(
            "ba-tuoc-monte-cristo", "Bá tước Monte Cristo",
            englishNames = listOf("The Count of Monte Cristo"),
            author = "Alexandre Dumas"
        ),
        Work(
            "ba-nguoi-linh-ngu-lam", "Ba người lính ngự lâm",
            englishNames = listOf("The Three Musketeers"),
            author = "Alexandre Dumas"
        ),
        Work(
            "nha-gia-kim", "Nhà giả kim",
            englishNames = listOf("The Alchemist"),
            author = "Paulo Coelho"
        ),
        Work(
            "hoang-tu-be", "Hoàng tử bé",
            englishNames = listOf("The Little Prince", "Le Petit Prince"),
            author = "Antoine de Saint-Exupéry"
        ),
        Work(
            "thep-da-toi-the-day", "Thép đã tôi thế đấy",
            englishNames = listOf("How the Steel Was Tempered"),
            author = "Nikolai Ostrovsky"
        ),
        Work(
            "ong-gia-va-bien-ca", "Ông già và biển cả",
            englishNames = listOf("The Old Man and the Sea"),
            author = "Ernest Hemingway"
        ),
        Work(
            "chuong-nguyen-hon-ai", "Chuông nguyện hồn ai",
            englishNames = listOf("For Whom the Bell Tolls"),
            author = "Ernest Hemingway"
        ),
        Work(
            "giet-con-chim-nhai", "Giết con chim nhại",
            englishNames = listOf("To Kill a Mockingbird"),
            author = "Harper Lee"
        ),
        Work(
            "cuon-theo-chieu-gio", "Cuốn theo chiều gió",
            englishNames = listOf("Gone with the Wind"),
            author = "Margaret Mitchell"
        ),
        Work(
            "tram-nam-co-don", "Trăm năm cô đơn",
            englishNames = listOf("One Hundred Years of Solitude"),
            author = "Gabriel García Márquez"
        ),
        Work(
            "alice-o-xu-so-than-tien", "Alice ở xứ sở thần tiên",
            englishNames = listOf("Alice's Adventures in Wonderland"),
            author = "Lewis Carroll"
        ),
        Work(
            "robinson-crusoe", "Rô-bin-sơn Cru-sô",
            englishNames = listOf("Robinson Crusoe"),
            author = "Daniel Defoe"
        ),
        Work(
            "tom-sawyer", "Những cuộc phiêu lưu của Tom Sawyer",
            englishNames = listOf("The Adventures of Tom Sawyer"),
            author = "Mark Twain"
        ),
        Work(
            "huckleberry-finn", "Những cuộc phiêu lưu của Huckleberry Finn",
            englishNames = listOf("Adventures of Huckleberry Finn"),
            author = "Mark Twain"
        ),
        Work(
            "sherlock-holmes", "Những vụ án Sherlock Holmes",
            englishNames = listOf("The Adventures of Sherlock Holmes"),
            author = "Arthur Conan Doyle"
        ),
        Work("moby-dick", "Moby Dick", englishNames = listOf("Moby-Dick"), author = "Herman Melville"),
        Work(
            "thuy-hu", "Thủy hử",
            englishNames = listOf("Water Margin", "Outlaws of the Marsh"),
            author = "Thi Nại Am"
        ),
        Work(
            "tam-quoc-dien-nghia", "Tam quốc diễn nghĩa",
            englishNames = listOf("Romance of the Three Kingdoms"),
            author = "La Quán Trung"
        ),
        Work(
            "hong-lau-mong", "Hồng lâu mộng",
            englishNames = listOf("Dream of the Red Chamber"),
            author = "Tào Tuyết Cần"
        ),
        Work(
            "tay-du-ky", "Tây du ký",
            englishNames = listOf("Journey to the West"),
            author = "Ngô Thừa Ân"
        ),
        Work(
            "dac-nhan-tam", "Đắc nhân tâm",
            englishNames = listOf("How to Win Friends and Influence People"),
            author = "Dale Carnegie"
        ),
        Work(
            "quang-ganh-lo-di-va-vui-song", "Quẳng gánh lo đi và vui sống",
            englishNames = listOf("How to Stop Worrying and Start Living"),
            author = "Dale Carnegie"
        ),
        Work(
            "nguoi-me", "Người mẹ",
            englishNames = listOf("Mother"),
            author = "Maxim Gorky"
        ),
        Work(
            "song-dong-em-dem", "Sông Đông êm đềm",
            englishNames = listOf("And Quiet Flows the Don"),
            author = "Mikhail Sholokhov"
        ),
        Work(
            "truyen-co-andersen", "Truyện cổ Andersen",
            englishNames = listOf("Andersen's Fairy Tales"),
            author = "Hans Christian Andersen"
        ),
        Work(
            "truyen-co-grimm", "Truyện cổ Grimm",
            englishNames = listOf("Grimms' Fairy Tales", "Brothers Grimm Fairy Tales"),
            author = "Brothers Grimm"
        ),
        Work(
            "nghin-le-mot-dem", "Nghìn lẻ một đêm",
            englishNames = listOf("One Thousand and One Nights", "Arabian Nights")
        ),
        Work(
            "ngu-ngon-aesop", "Ngụ ngôn Aesop",
            englishNames = listOf("Aesop's Fables"),
            author = "Aesop"
        ),

        // ── Tác phẩm thế giới (bổ sung) — tên dịch tiếng Việt thông dụng ──
        Work(
            "dai-gia-gatsby", "Đại gia Gatsby",
            aliases = listOf("Gatsby vĩ đại"),
            englishNames = listOf("The Great Gatsby"),
            author = "F. Scott Fitzgerald"
        ),
        Work(
            "1984", "1984",
            englishNames = listOf("1984", "Nineteen Eighty-Four"),
            author = "George Orwell"
        ),
        Work(
            "trai-suc-vat", "Trại súc vật",
            aliases = listOf("Trại chăn nuôi"),
            englishNames = listOf("Animal Farm"),
            author = "George Orwell"
        ),
        Work(
            "nguoi-hobbit", "Người Hobbit",
            aliases = listOf("Hobbit"),
            englishNames = listOf("The Hobbit"),
            author = "J.R.R. Tolkien"
        ),
        Work(
            "chua-te-nhung-chiec-nhan", "Chúa tể những chiếc nhẫn",
            englishNames = listOf("The Lord of the Rings"),
            author = "J.R.R. Tolkien"
        ),
        Work(
            "ly-tri-va-tinh-cam", "Lý trí và tình cảm",
            englishNames = listOf("Sense and Sensibility"),
            author = "Jane Austen"
        ),
        Work(
            "nhung-co-gai-nho", "Những cô gái nhỏ",
            aliases = listOf("Những người con gái nhỏ"),
            englishNames = listOf("Little Women"),
            author = "Louisa May Alcott"
        ),
        Work(
            "bai-ca-giang-sinh", "Bài ca Giáng sinh",
            aliases = listOf("Khúc ca mừng Giáng sinh"),
            englishNames = listOf("A Christmas Carol"),
            author = "Charles Dickens"
        ),
        Work("oliver-twist", "Oliver Twist", englishNames = listOf("Oliver Twist"), author = "Charles Dickens"),
        Work("david-copperfield", "David Copperfield", englishNames = listOf("David Copperfield"), author = "Charles Dickens"),
        Work(
            "nhung-ky-vong-lon", "Những kỳ vọng lớn",
            aliases = listOf("Những kỳ vọng lớn lao"),
            englishNames = listOf("Great Expectations"),
            author = "Charles Dickens"
        ),
        Work(
            "trai-tim-bong-toi", "Trái tim bóng tối",
            englishNames = listOf("Heart of Darkness"),
            author = "Joseph Conrad"
        ),
        Work(
            "chua-ruoi", "Chúa ruồi",
            englishNames = listOf("Lord of the Flies"),
            author = "William Golding"
        ),
        Work(
            "bat-tre-dong-xanh", "Bắt trẻ đồng xanh",
            englishNames = listOf("The Catcher in the Rye"),
            author = "J.D. Salinger"
        ),
        Work(
            "the-gioi-moi-tuoi-dep", "Thế giới mới tươi đẹp",
            englishNames = listOf("Brave New World"),
            author = "Aldous Huxley"
        ),
        Work("frankenstein", "Frankenstein", englishNames = listOf("Frankenstein"), author = "Mary Shelley"),
        Work("dracula", "Dracula", englishNames = listOf("Dracula"), author = "Bram Stoker"),
        Work(
            "buc-chan-dung-dorian-gray", "Bức chân dung Dorian Gray",
            englishNames = listOf("The Picture of Dorian Gray"),
            author = "Oscar Wilde"
        ),
        Work(
            "don-quixote", "Đôn Ki-hô-tê",
            aliases = listOf("Don Quixote"),
            englishNames = listOf("Don Quixote", "Don Quijote"),
            author = "Miguel de Cervantes"
        ),
        Work(
            "gulliver-du-ky", "Gulliver du ký",
            englishNames = listOf("Gulliver's Travels"),
            author = "Jonathan Swift"
        ),
        Work(
            "dao-giau-vang", "Đảo giấu vàng",
            englishNames = listOf("Treasure Island"),
            author = "Robert Louis Stevenson"
        ),
        Work(
            "cau-be-rung-xanh", "Cậu bé rừng xanh",
            aliases = listOf("Sách rừng xanh"),
            englishNames = listOf("The Jungle Book"),
            author = "Rudyard Kipling"
        ),
        Work(
            "vong-quanh-the-gioi-trong-80-ngay", "Vòng quanh thế giới trong 80 ngày",
            englishNames = listOf("Around the World in Eighty Days"),
            author = "Jules Verne"
        ),
        Work(
            "hai-van-dam-duoi-bien", "Hai vạn dặm dưới biển",
            aliases = listOf("Hai vạn dặm dưới đáy biển"),
            englishNames = listOf("Twenty Thousand Leagues Under the Seas"),
            author = "Jules Verne"
        ),
        Work("odyssey", "Ô-đi-xê", aliases = listOf("Odyssey"), englishNames = listOf("The Odyssey"), author = "Homer"),
        Work("iliad", "I-li-át", aliases = listOf("Iliad"), englishNames = listOf("The Iliad"), author = "Homer"),
        Work(
            "than-khuc", "Thần khúc",
            englishNames = listOf("The Divine Comedy"),
            author = "Dante Alighieri"
        ),
        Work("faust", "Faust", englishNames = listOf("Faust"), author = "Johann Wolfgang von Goethe"),
        Work(
            "ghi-chep-duoi-ham", "Ghi chép dưới hầm",
            aliases = listOf("Những ký ức dưới hầm"),
            englishNames = listOf("Notes from Underground"),
            author = "Fyodor Dostoevsky"
        ),
        Work(
            "bac-si-zhivago", "Bác sĩ Zhivago",
            englishNames = listOf("Doctor Zhivago"),
            author = "Boris Pasternak"
        ),
        Work(
            "tinh-yeu-thoi-tho-ta", "Tình yêu thời thổ tả",
            englishNames = listOf("Love in the Time of Cholera"),
            author = "Gabriel García Márquez"
        ),
        Work(
            "gia-tu-vu-khi", "Giã từ vũ khí",
            englishNames = listOf("A Farewell to Arms"),
            author = "Ernest Hemingway"
        ),
        Work(
            "mat-troi-van-moc", "Mặt trời vẫn mọc",
            englishNames = listOf("The Sun Also Rises"),
            author = "Ernest Hemingway"
        ),
        Work(
            "chu-a-mau-do", "Chữ A màu đỏ thắm",
            aliases = listOf("Vết chữ đỏ"),
            englishNames = listOf("The Scarlet Letter"),
            author = "Nathaniel Hawthorne"
        ),
        Work(
            "tieng-goi-noi-hoang-da", "Tiếng gọi nơi hoang dã",
            englishNames = listOf("The Call of the Wild"),
            author = "Jack London"
        ),
        Work(
            "nanh-trang", "Nanh trắng",
            englishNames = listOf("White Fang"),
            author = "Jack London"
        ),
        Work(
            "hoa-than", "Hóa thân",
            aliases = listOf("Sự biến hình"),
            englishNames = listOf("The Metamorphosis"),
            author = "Franz Kafka"
        ),
        Work(
            "vu-an", "Vụ án",
            aliases = listOf("Quá trình"),
            englishNames = listOf("The Trial"),
            author = "Franz Kafka"
        ),
        Work(
            "lau-dai", "Lâu đài",
            englishNames = listOf("The Castle"),
            author = "Franz Kafka"
        ),
        Work(
            "nguoi-xa-la", "Người xa lạ",
            englishNames = listOf("The Stranger", "L'Étranger"),
            author = "Albert Camus"
        ),
        Work(
            "dich-hach", "Dịch hạch",
            englishNames = listOf("The Plague"),
            author = "Albert Camus"
        ),
        Work(
            "lo-mo-so-5", "Lò mổ số 5",
            aliases = listOf("Lò mổ số năm"),
            englishNames = listOf("Slaughterhouse-Five"),
            author = "Kurt Vonnegut"
        ),
        Work(
            "chuyen-nguoi-hau-gai", "Chuyện người hầu gái",
            englishNames = listOf("The Handmaid's Tale"),
            author = "Margaret Atwood"
        ),
        Work(
            "nguoi-yeu-dau", "Người yêu dấu",
            englishNames = listOf("Beloved"),
            author = "Toni Morrison"
        ),
        Work(
            "nguoi-dua-dieu", "Người đua diều",
            englishNames = listOf("The Kite Runner"),
            author = "Khaled Hosseini"
        ),
        Work(
            "ngan-mat-troi-ruc-ro", "Ngàn mặt trời rực rỡ",
            englishNames = listOf("A Thousand Splendid Suns"),
            author = "Khaled Hosseini"
        ),
        Work(
            "ke-trom-sach", "Kẻ trộm sách",
            englishNames = listOf("The Book Thief"),
            author = "Markus Zusak"
        ),
        Work(
            "khong-gia-dinh", "Không gia đình",
            englishNames = listOf("Sans Famille", "Nobody's Boy"),
            author = "Hector Malot"
        ),
        Work(
            "harry-potter", "Harry Potter",
            englishNames = listOf("Harry Potter"),
            author = "J.K. Rowling"
        )
    )

    // Regex phải khai báo TRƯỚC [ENTRIES]: [norm] dùng chúng khi khởi tạo
    // ENTRIES; khai báo sau sẽ là null tại thời điểm đó (ExceptionInInitializer).
    private val NON_WORD = Regex("[^a-z0-9\\s]")
    private val EXTRA_SPACES = Regex("\\s+")

    private data class Entry(
        val work: Work,
        val normTitle: String,
        val normNames: List<String>
    )

    private val ENTRIES: List<Entry> = WORKS.map { work ->
        val normTitle = norm(work.titleVi)
        Entry(
            work = work,
            normTitle = normTitle,
            normNames = (listOf(work.titleVi) + work.aliases + work.englishNames)
                .map { norm(it) }
                .filter { it.isNotBlank() }
                .distinct()
        )
    }

    /** Bản đồ tên đã chuẩn hoá → tác phẩm (tra nhanh). */
    private val BY_NORM_NAME: Map<String, Work> = buildMap {
        ENTRIES.forEach { entry ->
            entry.normNames.forEach { name -> put(name, entry.work) }
        }
    }

    /** Bản đồ tựa Việt chuẩn hoá → tác phẩm (tra theo tựa chính). */
    private val BY_NORM_TITLE: Map<String, Work> = buildMap {
        ENTRIES.forEach { entry -> put(entry.normTitle, entry.work) }
    }

    /**
     * Tìm tác phẩm theo bất kỳ tên gọi nào (tựa Việt, alias, bản dịch).
     * Trả null khi không có trong chỉ mục.
     */
    fun find(query: String): Work? {
        val key = norm(query)
        if (key.isBlank()) return null
        return BY_NORM_NAME[key] ?: BY_NORM_TITLE[key]
    }

    /**
     * Mọi tên gọi khác của cùng tác phẩm (trừ chính cụm đã tra). Dùng để
     * không loại bản dịch khi lọc/xếp hạng.
     */
    fun aliasesFor(query: String): List<String> {
        val key = norm(query)
        val work = BY_NORM_NAME[key] ?: BY_NORM_TITLE[key] ?: return emptyList()
        val all = (listOf(work.titleVi) + work.aliases + work.englishNames)
            .map { norm(it) }
            .filter { it.isNotBlank() && it != key }
            .distinct()
        return all
    }

    /**
     * Tên dùng được cho nguồn quốc tế: tên ngoại ngữ giữ nguyên (dấu, hoa/thường
     * như bản gốc — "L'Étranger" không được bỏ dấu thành "le stranger"), kèm tên
     * Việt đã bỏ dấu để kho quốc tế dò được. Rỗng khi truy vấn không khớp.
     */
    fun internationalNames(query: String): List<String> {
        val key = norm(query)
        val work = BY_NORM_NAME[key] ?: BY_NORM_TITLE[key] ?: return emptyList()
        val english = work.englishNames.filter { it.isNotBlank() }
        val vi = (listOf(work.titleVi) + work.aliases)
            .map { norm(it) }
            .filter { it.isNotBlank() && it != key }
        return (english + vi).distinct()
    }

    /**
     * Tên tiếng Anh đầu tiên của tác phẩm (giữ nguyên dấu, chữ hoa), hoặc null
     * khi truy vấn không khớp / tác phẩm không có tên tiếng Anh.
     */
    fun englishName(query: String): String? {
        val work = find(query) ?: return null
        return work.englishNames.firstOrNull { it.isNotBlank() }
    }

    /**
     * Các tựa tiếng Việt khác của cùng tác phẩm (giữ nguyên dấu, trừ chính cụm
     * đã tra). Dùng cho Wikisource vi để thử `intitle:` với tựa thay thế
     * ("Đoạn trường tân thanh" thay "Truyện Kiều") — Wikipedia/Wikisource khớp
     * theo dấu tiếng Việt nên phải gửi bản có dấu.
     */
    fun vietnameseNames(query: String): List<String> {
        val key = norm(query)
        val work = BY_NORM_NAME[key] ?: BY_NORM_TITLE[key] ?: return emptyList()
        return (listOf(work.titleVi) + work.aliases)
            .filter { norm(it) != key }
            .distinct()
    }

    /** Tác giả của tác phẩm khớp truy vấn; rỗng nếu không biết. */
    fun authorFor(query: String): String {
        val work = find(query) ?: return ""
        return work.author
    }

    /** Chuẩn hoá khớp với SearchRelevance.clean: bỏ dấu, bỏ ký tự đặc biệt. */
    private fun norm(input: String): String =
        TextNormalizer.normalize(input)
            .replace(NON_WORD, " ")
            .replace(EXTRA_SPACES, " ")
            .trim()
}
