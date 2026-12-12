package com.festiva.friend.entity;

import com.festiva.i18n.Lang;

public enum Relationship {
    PARTNER("💑 Partner",      "💑 Партнёр"),
    WIFE("👰 Wife",            "👰 Жена"),
    HUSBAND("🤵 Husband",      "🤵 Муж"),
    MUM("👩 Mum",              "👩 Мама"),
    DAD("👨 Dad",              "👨 Папа"),
    SISTER("👧 Sister",        "👧 Сестра"),
    BROTHER("👦 Brother",      "👦 Брат"),
    DAUGHTER("🧒 Daughter",    "🧒 Дочь"),
    SON("👦 Son",              "👦 Сын"),
    GRANDMOTHER("👵 Grandma",  "👵 Бабушка"),
    GRANDFATHER("👴 Grandpa",  "👴 Дедушка"),
    AUNT("👩 Aunt",            "👩 Тётя"),
    UNCLE("👨 Uncle",          "👨 Дядя"),
    COUSIN("🧑 Cousin",        "🧑 Кузен/а"),
    FRIEND("👫 Friend",        "👫 Друг"),
    BEST_FRIEND("🌟 Best Friend", "🌟 Лучший друг"),
    MOTHER_IN_LAW("👩 Mother-in-law", "👩 Тёща"),
    FATHER_IN_LAW("👨 Father-in-law", "👨 Тесть"),
    COLLEAGUE("🤝 Colleague",  "🤝 Коллега"),
    CLASSMATE("🎓 Classmate",  "🎓 Одноклассник"),
    NEIGHBOUR("🏠 Neighbour",  "🏠 Сосед"),
    TEAMMATE("🏐 Teammate", "🏐 Товарищ по команде"),
    STUDENT("📚 Student", "📚 Ученик / ученица"),
    EMPLOYEE("💼 Employee", "💼 Сотрудник / сотрудница"),
    CLIENT("🤝 Client", "🤝 Клиент / клиентка"),
    PET("🐾 Pet", "🐾 Питомец"),
    FIANCE("💍 Fiancé", "💍 Жених"),
    FIANCEE("💍 Fiancée", "💍 Невеста"),
    GREAT_GRANDMOTHER("👵 Great-grandmother", "👵 Прабабушка"),
    GREAT_GRANDFATHER("👴 Great-grandfather", "👴 Прадедушка"),
    GREAT_GRANDCHILD("🧒 Great-grandchild", "🧒 Правнук / правнучка"),
    CHILDHOOD_FRIEND("🧸 Childhood friend", "🧸 Друг / подруга детства"),
    ONLINE_FRIEND("🌐 Online friend", "🌐 Интернет-друг / подруга"),
    ROOMMATE("🏠 Roommate", "🏠 Сосед / соседка по квартире"),
    MANAGER("💼 Manager", "💼 Руководитель"),
    BUSINESS_PARTNER("🤝 Business partner", "🤝 Бизнес-партнёр"),
    SON_IN_LAW("👨 Son-in-law", "👨 Зять"),
    DAUGHTER_IN_LAW("👩 Daughter-in-law", "👩 Невестка"),
    GODSON("👦 Godson", "👦 Крёстный сын"),
    GODDAUGHTER("👧 Goddaughter", "👧 Крёстная дочь"),
    STEPDAD("👨 Stepdad", "👨 Отчим"),
    STEPMUM("👩 Stepmum", "👩 Мачеха"),
    STEPSON("👦 Stepson", "👦 Пасынок"),
    STEPDAUGHTER("👧 Stepdaughter", "👧 Падчерица"),
    TEACHER("📚 Teacher", "📚 Учитель / учительница"),
    COACH("🏅 Coach", "🏅 Тренер"),
    NEPHEW("👦 Nephew", "👦 Племянник"),
    NIECE("👧 Niece", "👧 Племянница"),
    GRANDSON("👦 Grandson", "👦 Внук"),
    GRANDDAUGHTER("👧 Granddaughter", "👧 Внучка"),
    GODMOTHER("👩 Godmother", "👩 Крёстная"),
    GODFATHER("👨 Godfather", "👨 Крёстный"),
    MENTOR("🧭 Mentor", "🧭 Наставник / наставница"),
    ACQUAINTANCE("👋 Acquaintance", "👋 Знакомый / знакомая"),
    UNIVERSITY_FRIEND("🎓 University friend", "🎓 Однокурсник / однокурсница"),
    FAMILY_FRIEND("🏡 Family friend", "🏡 Друг семьи"),
    OTHER("👤 Other",          "👤 Другое");

    public final String labelEn;
    public final String labelRu;

    Relationship(String labelEn, String labelRu) {
        this.labelEn = labelEn;
        this.labelRu = labelRu;
    }

    public String label(Lang lang) {
        return lang == Lang.EN ? labelEn : labelRu;
    }
}
