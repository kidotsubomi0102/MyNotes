package com.yinji.my;

import java.util.ArrayList;
import java.util.List;

/**
 * 玩家档案：GetPlayerData 响应解析结果。
 * 字段编号来自官方客户端 descriptor（entity.PlayerData 及其子实体）。
 */
public final class Box {

    // ---- entity.PlayerData ----
    static final int PD_ITEMS = 1, PD_MEMBER_CARDS = 2, PD_SUPPORT_CARDS = 3, PD_BAND_ITEMS = 8,
            PD_RANK_EXP = 9, PD_LIVE_SCORE = 10, PD_CHARACTER_RANK = 12, PD_CHARACTER_FRIENDSHIP = 13,
            PD_LIVE_SKIP = 18, PD_GACHA_COUNT = 19, PD_LIVE_MUSIC = 20, PD_EXCHANGE_COUNT = 21,
            PD_MISSION_DATA = 24, PD_EVENTS = 25, PD_PROFILE = 34, PD_GEM = 6, PD_LIVE_BOOST = 7,
            PD_CHALLENGE_LIVE = 41, PD_MEMORY = 49, PD_VIP = 50, PD_COMBO_REWARD = 36;

    public Profile profile = new Profile();
    public Gem gem = new Gem();
    public LiveBoost boost = new LiveBoost();
    public Vip vip = new Vip();
    public int rankExp;
    public int liveSkipCount;
    public long liveSkipLast;

    public final List<MemberCard> memberCards = new ArrayList<>();
    public final List<SupportCard> supportCards = new ArrayList<>();
    public final List<CharacterRank> characters = new ArrayList<>();
    public final List<Friendship> friendships = new ArrayList<>();
    public final List<BandItem> bandItems = new ArrayList<>();
    public final List<Item> items = new ArrayList<>();
    public final List<LiveScore> liveScores = new ArrayList<>();
    public final List<LiveMusic> liveMusics = new ArrayList<>();
    public final List<GachaCount> gachaCounts = new ArrayList<>();
    public final List<ExchangeCount> exchangeCounts = new ArrayList<>();
    public final List<MissionCounter> missionCounters = new ArrayList<>();
    public final List<Event> events = new ArrayList<>();
    public final List<ChallengeLive> challengeLives = new ArrayList<>();
    /** 任务：常驻 / 限时 / 角色任务 */
    public final List<Mission> normalMissions = new ArrayList<>();
    public final List<Mission> limitedMissions = new ArrayList<>();
    public final List<CharacterMission> characterMissions = new ArrayList<>();
    /** 留影（Memory）解锁数量：乐曲 / 成员 / 应援 */
    public int memoryMusic, memoryMember, memorySupport;
    /** 未知字段编号，用于版本漂移诊断 */
    public final List<Integer> unknownFields = new ArrayList<>();

    // ---- 实体 ----
    public static final class Profile {
        public long profileId;
        public String name = "";
        public long favoriteMemberCardMasterId;
        public int rankExp;
    }

    public static final class Gem {
        public int free, paid, android, ios, ex;
    }

    public static final class LiveBoost {
        public int amount;
        public long previousRecoveryAt;
        public int dailyAdView;
    }

    public static final class Vip {
        public int point, consecutiveLoginCount, gainedRewardRank;
    }

    public static final class MemberCard {
        public long masterId;
        public int exp, awakeCount, cardRank, leaderSkillLevel, liveSkillLevel, performanceSkillLevel,
                linkSkillLevel, gekisouSkillLevel;
        public long gainAt;
    }

    public static final class SupportCard {
        public long masterId;
        public int exp, cardRank, duplicateCount;
        public long gainAt;
    }

    public static final class CharacterRank {
        public long characterId;
        public int exp;
    }

    public static final class Friendship {
        public long friendshipId;
        public int exp;
    }

    public static final class BandItem {
        public long masterId;
        public int level;
    }

    public static final class Item {
        public long masterId;
        public int amount;
    }

    public static final class LiveScore {
        public long musicId;
        public int difficulty, mode, highScore, clearStatus, maxCombo;
    }

    public static final class LiveMusic {
        public long musicId;
        public long gotAt;
    }

    public static final class GachaCount {
        public long gachaId, productId;
        public int count;
        public long lastExecute;
    }

    public static final class ExchangeCount {
        public long productId;
        public int count;
        public long lastExchange;
    }

    public static final class MissionCounter {
        public int missionType;
        public long param1, param2, progress;
    }

    public static final class Event {
        public long eventId;
        public int point, medal, boxGachaStep;
    }

    public static final class Mission {
        public long missionId, startCount, startAt;
        public boolean completed, received;
    }

    public static final class CharacterMission {
        public long characterId;
        public final List<Long> missionIds = new ArrayList<>();
    }

    public static final class ChallengeLive {
        public long eventId;
        public int point;
    }

    // ---- 解析 ----

    /** 解析 GetPlayerDataResponse（可含 gRPC 长度前缀） */
    public static Box parse(byte[] raw) {
        byte[] body = Pb.unframe(raw);
        Box box = new Box();
        Pb r = new Pb(body);
        while (r.next()) {
            if (r.field == 1 && r.wire == 2) {
                box.readPlayerData(r.sub());
            } else if (r.field == 6 && r.wire == 0) {
                box.accountId = r.value;
            } else if (r.field == 102) {
                box.unknownFields.add(102);
            }
        }
        return box;
    }

    /** GetPlayerDataResponse.accountid */
    public long accountId;

    private void readPlayerData(Pb r) {
        java.util.HashSet<Integer> seen = new java.util.HashSet<>();
        while (r.next()) {
            seen.add(r.field);
            switch (r.field) {
                case PD_ITEMS: {
                    Item it = new Item();
                    Pb s = r.sub();
                    while (s.next()) {
                        if (s.field == 1) it.masterId = s.value;
                        else if (s.field == 2) it.amount = s.int32();
                    }
                    items.add(it);
                    break;
                }
                case PD_MEMBER_CARDS: {
                    MemberCard c = new MemberCard();
                    Pb s = r.sub();
                    while (s.next()) {
                        switch (s.field) {
                            case 2: c.masterId = s.value; break;
                            case 3: c.exp = s.int32(); break;
                            case 4: c.awakeCount = s.int32(); break;
                            case 5: c.cardRank = s.int32(); break;
                            case 6: c.leaderSkillLevel = s.int32(); break;
                            case 7: c.liveSkillLevel = s.int32(); break;
                            case 8: c.performanceSkillLevel = s.int32(); break;
                            case 9: c.gainAt = s.value; break;
                            case 10: c.linkSkillLevel = s.int32(); break;
                            case 11: c.gekisouSkillLevel = s.int32(); break;
                        }
                    }
                    memberCards.add(c);
                    break;
                }
                case PD_SUPPORT_CARDS: {
                    SupportCard c = new SupportCard();
                    Pb s = r.sub();
                    while (s.next()) {
                        switch (s.field) {
                            case 2: c.masterId = s.value; break;
                            case 3: c.exp = s.int32(); break;
                            case 5: c.cardRank = s.int32(); break;
                            case 6: c.gainAt = s.value; break;
                            case 7: c.duplicateCount = s.int32(); break;
                        }
                    }
                    supportCards.add(c);
                    break;
                }
                case PD_CHARACTER_RANK: {
                    CharacterRank c = new CharacterRank();
                    Pb s = r.sub();
                    while (s.next()) {
                        if (s.field == 1) c.characterId = s.value;
                        else if (s.field == 2) c.exp = s.int32();
                    }
                    characters.add(c);
                    break;
                }
                case PD_CHARACTER_FRIENDSHIP: {
                    Friendship f = new Friendship();
                    Pb s = r.sub();
                    while (s.next()) {
                        if (s.field == 1) f.friendshipId = s.value;
                        else if (s.field == 2) f.exp = s.int32();
                    }
                    friendships.add(f);
                    break;
                }
                case PD_BAND_ITEMS: {
                    BandItem b = new BandItem();
                    Pb s = r.sub();
                    while (s.next()) {
                        if (s.field == 1) b.masterId = s.value;
                        else if (s.field == 2) b.level = s.int32();
                    }
                    bandItems.add(b);
                    break;
                }
                case PD_LIVE_SCORE: {
                    LiveScore sc = new LiveScore();
                    Pb s = r.sub();
                    while (s.next()) {
                        switch (s.field) {
                            case 1: sc.highScore = s.int32(); break;
                            case 2: sc.clearStatus = s.int32(); break;
                            case 3: sc.musicId = s.value; break;
                            case 4: sc.difficulty = s.int32(); break;
                            case 5: sc.mode = s.int32(); break;
                            case 6: sc.maxCombo = s.int32(); break;
                        }
                    }
                    liveScores.add(sc);
                    break;
                }
                case PD_LIVE_MUSIC: {
                    LiveMusic m = new LiveMusic();
                    Pb s = r.sub();
                    while (s.next()) {
                        if (s.field == 1) m.musicId = s.value;
                        else if (s.field == 2) m.gotAt = s.value;
                    }
                    liveMusics.add(m);
                    break;
                }
                case PD_LIVE_SKIP: {
                    Pb s = r.sub();
                    while (s.next()) {
                        if (s.field == 1) liveSkipCount = s.int32();
                        else if (s.field == 2) liveSkipLast = s.value;
                    }
                    break;
                }
                case PD_GACHA_COUNT: {
                    GachaCount g = new GachaCount();
                    Pb s = r.sub();
                    while (s.next()) {
                        switch (s.field) {
                            case 1: g.gachaId = s.value; break;
                            case 2: g.productId = s.value; break;
                            case 3: g.count = s.int32(); break;
                            case 4: g.lastExecute = s.value; break;
                        }
                    }
                    gachaCounts.add(g);
                    break;
                }
                case PD_EXCHANGE_COUNT: {
                    ExchangeCount e = new ExchangeCount();
                    Pb s = r.sub();
                    while (s.next()) {
                        switch (s.field) {
                            case 1: e.productId = s.value; break;
                            case 2: e.count = s.int32(); break;
                            case 3: e.lastExchange = s.value; break;
                        }
                    }
                    exchangeCounts.add(e);
                    break;
                }
                case PD_MISSION_DATA: {
                    Pb s = r.sub();
                    while (s.next()) {
                        if (s.field == 1) readMissionCounter(s.sub());
                        else if (s.field == 2) normalMissions.add(readMission(s.sub()));
                        else if (s.field == 3) limitedMissions.add(readMission(s.sub()));
                        else if (s.field == 4) {
                            CharacterMission cm = new CharacterMission();
                            Pb c = s.sub();
                            while (c.next()) {
                                if (c.field == 1) cm.characterId = c.value;
                                else if (c.field == 2) {
                                    if (c.wire == 0) cm.missionIds.add(c.value);
                                    else for (long id : c.varints()) cm.missionIds.add(id);
                                }
                            }
                            characterMissions.add(cm);
                        }
                    }
                    break;
                }
                case PD_EVENTS: {
                    Event e = new Event();
                    Pb s = r.sub();
                    while (s.next()) {
                        switch (s.field) {
                            case 1: e.eventId = s.value; break;
                            case 2: e.point = s.int32(); break;
                            case 3: e.medal = s.int32(); break;
                            case 4: e.boxGachaStep = s.int32(); break;
                        }
                    }
                    events.add(e);
                    break;
                }
                case PD_CHALLENGE_LIVE: {
                    ChallengeLive c = new ChallengeLive();
                    Pb s = r.sub();
                    while (s.next()) {
                        if (s.field == 1) c.eventId = s.value;
                        else if (s.field == 2) c.point = s.int32();
                    }
                    challengeLives.add(c);
                    break;
                }
                case PD_PROFILE: {
                    Pb s = r.sub();
                    while (s.next()) {
                        switch (s.field) {
                            case 1: profile.profileId = parseLong(s.str()); break;
                            case 2: profile.name = s.str(); break;
                            case 3: profile.rankExp = s.int32(); break;
                            case 6: if (profile.profileId == 0) profile.profileId = s.value; break;
                            case 7: profile.favoriteMemberCardMasterId = s.value; break;
                        }
                    }
                    break;
                }
                case PD_GEM: {
                    Pb s = r.sub();
                    while (s.next()) {
                        switch (s.field) {
                            case 1: gem.free = s.int32(); break;
                            case 2: gem.paid = s.int32(); break;
                            case 3: gem.android = s.int32(); break;
                            case 4: gem.ios = s.int32(); break;
                            case 5: gem.ex = s.int32(); break;
                        }
                    }
                    break;
                }
                case PD_LIVE_BOOST: {
                    Pb s = r.sub();
                    while (s.next()) {
                        switch (s.field) {
                            case 1: boost.amount = s.int32(); break;
                            case 2: boost.previousRecoveryAt = s.value; break;
                            case 3: boost.dailyAdView = s.int32(); break;
                        }
                    }
                    break;
                }
                case PD_VIP: {
                    Pb s = r.sub();
                    while (s.next()) {
                        switch (s.field) {
                            case 1: vip.point = s.int32(); break;
                            case 2: vip.consecutiveLoginCount = s.int32(); break;
                            case 7: vip.gainedRewardRank = s.int32(); break;
                        }
                    }
                    break;
                }
                case PD_MEMORY: {
                    Pb s = r.sub();
                    while (s.next()) {
                        if (s.field == 1) {
                            Pb c = s.sub();
                            while (c.next()) memoryMusic++;
                        } else if (s.field == 2) {
                            Pb c = s.sub();
                            while (c.next()) memoryMember++;
                        } else if (s.field == 3) {
                            Pb c = s.sub();
                            while (c.next()) memorySupport++;
                        }
                    }
                    break;
                }
                case PD_RANK_EXP:
                    rankExp = r.int32();
                    profile.rankExp = rankExp;
                    break;
                default:
                    break;
            }
        }
        for (int f : seen) {
            if (!KNOWN_PD.contains(f)) unknownFields.add(f);
        }
    }

    private Mission readMission(Pb r) {
        Mission m = new Mission();
        while (r.next()) {
            switch (r.field) {
                case 1: m.missionId = r.value; break;
                case 2: m.startCount = r.value; break;
                case 3: m.completed = r.bool(); break;
                case 4: m.received = r.bool(); break;
                case 5: m.startAt = r.value; break;
            }
        }
        return m;
    }

    private void readMissionCounter(Pb r) {
        MissionCounter m = new MissionCounter();
        while (r.next()) {
            switch (r.field) {
                case 1: m.missionType = r.int32(); break;
                case 2: m.param1 = r.value; break;
                case 3: m.param2 = r.value; break;
                case 4: m.progress = r.value; break;
            }
        }
        missionCounters.add(m);
    }

    private static final java.util.HashSet<Integer> KNOWN_PD = new java.util.HashSet<>(java.util.Arrays.asList(
            PD_ITEMS, PD_MEMBER_CARDS, PD_SUPPORT_CARDS, 4, 5, PD_GEM, PD_LIVE_BOOST, PD_BAND_ITEMS,
            PD_RANK_EXP, PD_LIVE_SCORE, 11, PD_CHARACTER_RANK, PD_CHARACTER_FRIENDSHIP, 14, 15, 16, 17,
            PD_LIVE_SKIP, PD_GACHA_COUNT, PD_LIVE_MUSIC, PD_EXCHANGE_COUNT, 22, 23, PD_MISSION_DATA,
            PD_EVENTS, 26, 27, 28, 29, 30, 31, 32, 33, PD_PROFILE, 35, PD_COMBO_REWARD, 37, 38, 39, 40,
            PD_CHALLENGE_LIVE, 42, 43, 44, 45, 46, 47, 48, PD_MEMORY, PD_VIP, 51, 52, 53, 54, 55, 56, 57,
            58, 59, 60));

    static long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /** 简要计数，用于界面与日志 */
    public String summary() {
        return "卡牌 " + memberCards.size()
                + " · 留影 " + supportCards.size()
                + " · 角色 " + characters.size()
                + " · 羁绊 " + friendships.size()
                + " · 乐队道具 " + bandItems.size()
                + " · 道具 " + items.size()
                + " · 成绩 " + liveScores.size()
                + " · 任务 " + (normalMissions.size() + limitedMissions.size())
                + " · 任务计数 " + missionCounters.size();
    }
}
