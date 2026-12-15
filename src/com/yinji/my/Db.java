package com.yinji.my;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 本地档案库。
 *
 * 幂等策略：
 *  - 阵容类数据（卡牌/留影/成绩…）是服务端快照 → 每次同步整体替换；
 *  - 抽卡记录只增不减（服务端只回最近若干条）→ 按签名去重追加。
 */
public final class Db extends SQLiteOpenHelper {

    private static final String NAME = "yinji.db";
    private static final int VERSION = 1;

    public Db(Context context) { super(context, NAME, null, VERSION); this.ctx = context; }

    private final Context ctx;

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE meta(k TEXT PRIMARY KEY, v TEXT)");
        db.execSQL("CREATE TABLE profile(id TEXT PRIMARY KEY, account_id INTEGER, name TEXT, rank_exp INTEGER,"
                + " favorite_card INTEGER, gem_free INTEGER, gem_paid INTEGER, boost INTEGER,"
                + " vip_point INTEGER, vip_rank INTEGER, live_skip INTEGER)");
        db.execSQL("CREATE TABLE member_card(master_id INTEGER PRIMARY KEY, exp INTEGER, awake INTEGER,"
                + " card_rank INTEGER, leader_skill INTEGER, live_skill INTEGER, performance_skill INTEGER,"
                + " link_skill INTEGER, gekisou_skill INTEGER, gain_at INTEGER)");
        db.execSQL("CREATE TABLE support_card(master_id INTEGER PRIMARY KEY, exp INTEGER, card_rank INTEGER,"
                + " dup INTEGER, gain_at INTEGER)");
        db.execSQL("CREATE TABLE character(master_id INTEGER PRIMARY KEY, exp INTEGER)");
        db.execSQL("CREATE TABLE friendship(master_id INTEGER PRIMARY KEY, exp INTEGER)");
        db.execSQL("CREATE TABLE band_item(master_id INTEGER PRIMARY KEY, level INTEGER)");
        db.execSQL("CREATE TABLE item(master_id INTEGER PRIMARY KEY, amount INTEGER)");
        db.execSQL("CREATE TABLE live_score(music_id INTEGER, difficulty INTEGER, mode INTEGER,"
                + " high_score INTEGER, clear_status INTEGER, max_combo INTEGER,"
                + " PRIMARY KEY(music_id, difficulty, mode))");
        db.execSQL("CREATE TABLE live_music(music_id INTEGER PRIMARY KEY, got_at INTEGER)");
        db.execSQL("CREATE TABLE gacha_count(gacha_id INTEGER, product_id INTEGER, count INTEGER,"
                + " last_execute INTEGER, PRIMARY KEY(gacha_id, product_id))");
        db.execSQL("CREATE TABLE exchange_count(product_id INTEGER PRIMARY KEY, count INTEGER, last_exchange INTEGER)");
        db.execSQL("CREATE TABLE mission_counter(mission_type INTEGER, param1 INTEGER, param2 INTEGER,"
                + " progress INTEGER, PRIMARY KEY(mission_type, param1, param2))");
        db.execSQL("CREATE TABLE mission(mission_id INTEGER, kind TEXT, start_count INTEGER, completed INTEGER,"
                + " received INTEGER, start_at INTEGER, PRIMARY KEY(mission_id, kind))");
        db.execSQL("CREATE TABLE character_mission(character_id INTEGER, mission_id INTEGER,"
                + " PRIMARY KEY(character_id, mission_id))");
        db.execSQL("CREATE TABLE event(event_id INTEGER PRIMARY KEY, point INTEGER, medal INTEGER, box_step INTEGER)");
        db.execSQL("CREATE TABLE challenge_live(event_id INTEGER PRIMARY KEY, point INTEGER)");
        db.execSQL("CREATE TABLE gacha_record(sig TEXT PRIMARY KEY, gacha_id INTEGER, product_id INTEGER,"
                + " executed_at INTEGER, free_gem INTEGER, paid_gem INTEGER, ticket INTEGER)");
        db.execSQL("CREATE TABLE gacha_prize(sig TEXT, idx INTEGER, prize_id INTEGER, converted INTEGER,"
                + " PRIMARY KEY(sig, idx))");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) { }

    /** 整体写入一次快照；返回写入的行数统计 */
    public Map<String, Integer> saveSnapshot(Box box) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("profile", null, null);
            ContentValues p = new ContentValues();
            p.put("id", String.valueOf(box.profile.profileId));
            p.put("account_id", box.accountId);
            p.put("name", box.profile.name);
            p.put("rank_exp", box.rankExp);
            p.put("favorite_card", box.profile.favoriteMemberCardMasterId);
            p.put("gem_free", box.gem.free);
            p.put("gem_paid", box.gem.paid);
            p.put("boost", box.boost.amount);
            p.put("vip_point", box.vip.point);
            p.put("vip_rank", box.vip.gainedRewardRank);
            p.put("live_skip", box.liveSkipCount);
            db.insert("profile", null, p);

            for (String t : new String[]{"member_card", "support_card", "character", "friendship",
                    "band_item", "item", "live_score", "live_music", "gacha_count", "exchange_count",
                    "mission_counter", "mission", "character_mission", "event", "challenge_live"}) {
                db.delete(t, null, null);
            }
            for (Box.MemberCard c : box.memberCards) {
                ContentValues v = new ContentValues();
                v.put("master_id", c.masterId); v.put("exp", c.exp); v.put("awake", c.awakeCount);
                v.put("card_rank", c.cardRank); v.put("leader_skill", c.leaderSkillLevel);
                v.put("live_skill", c.liveSkillLevel); v.put("performance_skill", c.performanceSkillLevel);
                v.put("link_skill", c.linkSkillLevel); v.put("gekisou_skill", c.gekisouSkillLevel);
                v.put("gain_at", c.gainAt);
                db.insert("member_card", null, v);
            }
            counts.put("卡牌", box.memberCards.size());

            for (Box.SupportCard c : box.supportCards) {
                ContentValues v = new ContentValues();
                v.put("master_id", c.masterId); v.put("exp", c.exp); v.put("card_rank", c.cardRank);
                v.put("dup", c.duplicateCount); v.put("gain_at", c.gainAt);
                db.insert("support_card", null, v);
            }
            counts.put("留影", box.supportCards.size());

            for (Box.CharacterRank c : box.characters) {
                ContentValues v = new ContentValues();
                v.put("master_id", c.characterId); v.put("exp", c.exp);
                db.insert("character", null, v);
            }
            counts.put("角色", box.characters.size());

            for (Box.Friendship f : box.friendships) {
                ContentValues v = new ContentValues();
                v.put("master_id", f.friendshipId); v.put("exp", f.exp);
                db.insert("friendship", null, v);
            }
            counts.put("羁绊", box.friendships.size());

            for (Box.BandItem b : box.bandItems) {
                ContentValues v = new ContentValues();
                v.put("master_id", b.masterId); v.put("level", b.level);
                db.insert("band_item", null, v);
            }
            counts.put("乐队道具", box.bandItems.size());

            for (Box.Item it : box.items) {
                ContentValues v = new ContentValues();
                v.put("master_id", it.masterId); v.put("amount", it.amount);
                db.insert("item", null, v);
            }
            counts.put("道具", box.items.size());

            for (Box.LiveScore s : box.liveScores) {
                ContentValues v = new ContentValues();
                v.put("music_id", s.musicId); v.put("difficulty", s.difficulty); v.put("mode", s.mode);
                v.put("high_score", s.highScore); v.put("clear_status", s.clearStatus);
                v.put("max_combo", s.maxCombo);
                db.insert("live_score", null, v);
            }
            counts.put("乐曲成绩", box.liveScores.size());

            for (Box.LiveMusic m : box.liveMusics) {
                ContentValues v = new ContentValues();
                v.put("music_id", m.musicId); v.put("got_at", m.gotAt);
                db.insert("live_music", null, v);
            }
            counts.put("已解锁乐曲", box.liveMusics.size());

            for (Box.GachaCount g : box.gachaCounts) {
                ContentValues v = new ContentValues();
                v.put("gacha_id", g.gachaId); v.put("product_id", g.productId);
                v.put("count", g.count); v.put("last_execute", g.lastExecute);
                db.insert("gacha_count", null, v);
            }
            for (Box.ExchangeCount e : box.exchangeCounts) {
                ContentValues v = new ContentValues();
                v.put("product_id", e.productId); v.put("count", e.count);
                v.put("last_exchange", e.lastExchange);
                db.insert("exchange_count", null, v);
            }
            for (Box.MissionCounter m : box.missionCounters) {
                ContentValues v = new ContentValues();
                v.put("mission_type", m.missionType); v.put("param1", m.param1);
                v.put("param2", m.param2); v.put("progress", m.progress);
                db.insert("mission_counter", null, v);
            }
            counts.put("任务计数", box.missionCounters.size());

            for (Box.Mission m : box.normalMissions) insertMission(db, m, "normal");
            for (Box.Mission m : box.limitedMissions) insertMission(db, m, "limited");
            for (Box.CharacterMission cm : box.characterMissions) {
                for (Long id : cm.missionIds) {
                    ContentValues v = new ContentValues();
                    v.put("character_id", cm.characterId);
                    v.put("mission_id", id);
                    db.insertWithOnConflict("character_mission", null, v, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            counts.put("任务", box.normalMissions.size() + box.limitedMissions.size());

            for (Box.Event e : box.events) {
                ContentValues v = new ContentValues();
                v.put("event_id", e.eventId); v.put("point", e.point);
                v.put("medal", e.medal); v.put("box_step", e.boxGachaStep);
                db.insert("event", null, v);
            }
            for (Box.ChallengeLive c : box.challengeLives) {
                ContentValues v = new ContentValues();
                v.put("event_id", c.eventId); v.put("point", c.point);
                db.insert("challenge_live", null, v);
            }

            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        setMeta("last_sync", String.valueOf(System.currentTimeMillis()));
        setMeta("account", box.profile.profileId + " " + box.profile.name);
        return counts;
    }

    private static void insertMission(SQLiteDatabase db, Box.Mission m, String kind) {
        ContentValues v = new ContentValues();
        v.put("mission_id", m.missionId);
        v.put("kind", kind);
        v.put("start_count", m.startCount);
        v.put("completed", m.completed ? 1 : 0);
        v.put("received", m.received ? 1 : 0);
        v.put("start_at", m.startAt);
        db.insertWithOnConflict("mission", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** 追加抽卡记录，按签名去重 */
    public int saveGacha(Gacha gacha) {
        SQLiteDatabase db = getWritableDatabase();
        int added = 0;
        db.beginTransaction();
        try {
            for (Gacha.Record r : gacha.records) {
                String sig = r.signature();
                ContentValues v = new ContentValues();
                v.put("sig", sig); v.put("gacha_id", r.gachaId); v.put("product_id", r.productId);
                v.put("executed_at", r.executedAt); v.put("free_gem", r.freeGem);
                v.put("paid_gem", r.paidGem); v.put("ticket", r.ticket);
                if (db.insertWithOnConflict("gacha_record", null, v, SQLiteDatabase.CONFLICT_IGNORE) != -1) {
                    added++;
                    for (int i = 0; i < r.prizeIds.size(); i++) {
                        ContentValues pv = new ContentValues();
                        pv.put("sig", sig); pv.put("idx", i); pv.put("prize_id", r.prizeIds.get(i));
                        pv.put("converted", r.converted.get(i) ? 1 : 0);
                        db.insertWithOnConflict("gacha_prize", null, pv, SQLiteDatabase.CONFLICT_IGNORE);
                    }
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return added;
    }

    public void setMeta(String key, String value) {
        ContentValues v = new ContentValues();
        v.put("k", key); v.put("v", value);
        getWritableDatabase().insertWithOnConflict("meta", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public String getMeta(String key) {
        Cursor c = getReadableDatabase().rawQuery("SELECT v FROM meta WHERE k=?", new String[]{key});
        try {
            return c.moveToFirst() ? c.getString(0) : null;
        } finally {
            c.close();
        }
    }

    /** 分发版隐私：彻底移除历史遗留的账号邮箱与凭证，避免在任何设备上回填显示。 */
    public void clearSensitiveMeta() {
        String[] keys = {"email", "sdk_uid", "player_id", "credential", "sdk_access_key"};
        SQLiteDatabase w = getWritableDatabase();
        for (String k : keys) w.delete("meta", "k=?", new String[]{k});
    }

    public int count(String table) {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + table, null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    /** 界面用：抽卡记录文本（按时间倒序，id 已按 haneoka 目录翻成名称） */
    public String gachaReport(int limit) {
        SQLiteDatabase d = getReadableDatabase();
        Catalog catalog = Catalog.get(ctx);
        StringBuilder sb = new StringBuilder();
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MM-dd HH:mm",
                java.util.Locale.CHINA);
        int total = count("gacha_record");
        sb.append("共 ").append(total).append(" 条记录，下面是最新 ")
                .append(Math.min(limit, total)).append(" 条\n");
        sb.append(catalog.loaded() ? "id 已按 haneoka 目录对照 " + catalog.release
                : "未加载目录，显示原始 id").append("\n");
        sb.append("※ 表示服务端标了 converted（重复卡已转换/兑换）\n\n");
        Cursor c = d.rawQuery("SELECT sig, gacha_id, product_id, executed_at, free_gem, paid_gem, ticket"
                + " FROM gacha_record ORDER BY executed_at DESC LIMIT ?", new String[]{String.valueOf(limit)});
        try {
            while (c.moveToNext()) {
                String sig = c.getString(0);
                sb.append(f.format(new java.util.Date(c.getLong(3) * 1000L)))
                        .append("  ").append(catalog.pool(c.getLong(1)));
                int draws = catalog.draws(c.getLong(2));
                sb.append(" · ").append(draws > 0 ? (draws == 1 ? "单抽" : draws + "连") : "商品 " + c.getLong(2));
                long free = c.getLong(4), paid = c.getLong(5), ticket = c.getLong(6);
                if (free > 0 || paid > 0 || ticket > 0) {
                    sb.append("（");
                    if (free > 0) sb.append("免费石 ").append(free).append(' ');
                    if (paid > 0) sb.append("有偿石 ").append(paid).append(' ');
                    if (ticket > 0) sb.append("券 ").append(ticket).append(' ');
                    sb.setLength(sb.length() - 1);
                    sb.append("）");
                }
                sb.append('\n');
                Cursor p = d.rawQuery("SELECT prize_id, converted FROM gacha_prize WHERE sig=? ORDER BY idx",
                        new String[]{sig});
                try {
                    if (p.getCount() == 0) {
                        sb.append("    → 无产出\n");
                    } else {
                        // 同名产物合并计数，重复（已兑换）单独标注
                        Map<String, Integer> agg = new LinkedHashMap<>();
                        while (p.moveToNext()) {
                            String name = catalog.prize(p.getLong(0));
                            if (p.getInt(1) != 0) name += "※";
                            Integer n = agg.get(name);
                            agg.put(name, n == null ? 1 : n + 1);
                        }
                        sb.append("    → ");
                        boolean first = true;
                        for (Map.Entry<String, Integer> e : agg.entrySet()) {
                            if (!first) sb.append('、');
                            first = false;
                            sb.append(e.getKey());
                            if (e.getValue() > 1) sb.append('×').append(e.getValue());
                        }
                        sb.append('\n');
                    }
                } finally {
                    p.close();
                }
            }
        } finally {
            c.close();
        }
        return sb.toString().trim();
    }

    /** 界面用：一行摘要 */
    public String describe() {
        String account = getMeta("account");
        if (account == null) return "尚未同步过账号数据";
        return "卡牌 " + count("member_card")
                + " · 留影 " + count("support_card")
                + " · 角色 " + count("character")
                + " · 羁绊 " + count("friendship")
                + " · 乐队道具 " + count("band_item")
                + " · 道具 " + count("item")
                + " · 成绩 " + count("live_score")
                + " · 任务 " + count("mission")
                + " · 抽卡 " + count("gacha_record")
                + " · 任务计数 " + count("mission_counter");
    }

    /** 界面用：玩家昵称（profile.name），读不到返回空串 */
    public String playerName() {
        Cursor c = null;
        try {
            c = getReadableDatabase().rawQuery("SELECT name FROM profile LIMIT 1", null);
            if (c.moveToFirst()) {
                String n = c.getString(0);
                return n == null ? "" : n.trim();
            }
        } catch (Exception ignored) {
            // 表不存在或未同步
        } finally {
            if (c != null) c.close();
        }
        return "";
    }
}
