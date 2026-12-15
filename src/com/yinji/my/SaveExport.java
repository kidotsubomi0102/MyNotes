package com.yinji.my;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * 把 GetPlayerData 的响应导成 haneoka 存档快照结构（1.json 同款 schema haneoka-game-save-v1）。
 *
 * <p>字段名、嵌套层级、数值转字符串的规则都对齐 1.json：
 * 每个键以 {@code _} 前缀 + 驼峰；所有整数（含 int32/enum）都写成十进制字符串；
 * 布尔保持 true/false；时间写成 {@code MM/dd/yyyy HH:mm:ss}（UTC，与 1.json 一致）。
 *
 * <p>拿不到的段（settings/persist/permanent 是客户端本地状态）输出空对象，
 * 并在根节点 {@code _missing} 里列出本应存在但本次未生成的键，方便核对。
 * 另外补两段 1.json 没有、但服务端确实有的数据：{@code _gachaHistories}（逐抽记录+产物）
 * 与 {@code _liveMusicPlayCounts}（分曲/分难度演奏次数），列在根节点 {@code _extras}。
 */
public final class SaveExport {

    private static final TimeZone TZ = TimeZone.getTimeZone("UTC");

    public static String build(byte[] response, String server) throws Exception {
        Pb r = new Pb(Pb.unframe(response));
        byte[] playerData = null, limitation = null;
        while (r.next()) {
            if (r.wire != 2) continue;
            if (r.field == 1 && playerData == null) playerData = r.bytes();
            else if (r.field == 3 && limitation == null) limitation = r.bytes();
        }
        if (playerData == null) throw new IllegalStateException("响应里没有 player_data");
        return toJson(playerData, limitation, server);
    }

    /**
     * 单独导出抽卡记录：按 haneoka 官方独立抽卡历史文档格式
     * {@code haneoka-gacha-history-v1}（与 haneoka-gacha-global-hmt.json 同构）。
     * 数值保持原生 JSON 数字/布尔（该格式不用字符串化），prizeId/poolId/productId 为字符串。
     */
    public static String buildGacha(byte[] playerResponse, byte[] gachaResponse, String server)
            throws Exception {
        if (gachaResponse == null || gachaResponse.length == 0)
            throw new IllegalStateException("还没有抽卡数据：先同步一次");
        String saveServer = server == null || server.isEmpty() ? "intl" : server;
        String region = "global-hmt";
        Gacha gacha = Gacha.parse(gachaResponse);

        String profileId = "";
        try {
            profileId = new JSONObject(build(playerResponse, saveServer))
                    .getJSONObject("player").optString("_profileId");
        } catch (Exception ignored) {
            // 拿不到 profileId 时不写 accountKey（该字段可选）
        }

        JSONObject source = new JSONObject();
        source.put("server", region);
        source.put("clientVersion", GsLogin.APP_VER);
        if (profileId != null && !profileId.isEmpty()) {
            source.put("accountKey", historyAccountKey(saveServer, region, profileId));
        }

        java.util.List<Gacha.Record> recs = new ArrayList<>(gacha.records);
        java.util.Collections.sort(recs, new java.util.Comparator<Gacha.Record>() {
            @Override public int compare(Gacha.Record a, Gacha.Record b) {
                return Long.compare(b.executedAt, a.executedAt);
            }
        });
        JSONArray batches = new JSONArray();
        for (Gacha.Record rec : recs) {
            JSONObject b = new JSONObject();
            b.put("poolId", String.valueOf(rec.gachaId));
            b.put("productId", String.valueOf(rec.productId));
            b.put("executedAt", rec.executedAt);
            b.put("freeGems", rec.freeGem);
            b.put("paidGems", rec.paidGem);
            b.put("tickets", rec.ticket);
            JSONArray prizes = new JSONArray();
            for (int i = 0; i < rec.prizeIds.size(); i++) {
                JSONObject prize = new JSONObject();
                prize.put("prizeId", String.valueOf(rec.prizeIds.get(i)));
                prize.put("converted", i < rec.converted.size() && rec.converted.get(i));
                prizes.put(prize);
            }
            b.put("prizes", prizes);
            batches.put(b);
        }

        JSONObject coverage = new JSONObject();
        coverage.put("scope", "server-returned");
        coverage.put("retentionDays", JSONObject.NULL);
        coverage.put("orderWithinBatch", JSONObject.NULL);

        JSONObject root = new JSONObject();
        root.put("schema", "haneoka-gacha-history-v1");
        root.put("source", source);
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        iso.setTimeZone(TZ);
        root.put("queriedAt", iso.format(new Date()));
        root.put("historyKind", "execution");
        root.put("legacyOmittedCount", gacha.legacyCount);
        root.put("coverage", coverage);
        root.put("batches", batches);
        return root.toString(2);
    }

    /**
     * haneoka 的账号键算法（src/lib/game-tool-accounts.ts historyKeyFromGameToolAccount）：
     * acct = sha256("{saveServer}:{profileId}")
     * key  = sha256("{historyServer}:{acct}-{historyServer}")
     */
    private static String historyAccountKey(String saveServer, String historyServer, String profileId)
            throws Exception {
        String acct = sha256Hex(saveServer + ":" + profileId);
        return sha256Hex(historyServer + ":" + acct + "-" + historyServer);
    }

    private static String sha256Hex(String text) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(text.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte x : d) sb.append(String.format("%02x", x & 0xff));
        return sb.toString();
    }

    // ---------- 中间态：先按字段号收集，再统一组装 ----------

    private static final class Row {
        double[] nums = new double[0];
        final Map<Integer, Long> v = new LinkedHashMap<>();
        final Map<Integer, String> s = new LinkedHashMap<>();
        final Map<Integer, Boolean> b = new LinkedHashMap<>();
        final Map<Integer, List<Long>> iv = new LinkedHashMap<>();
        final Map<Integer, List<byte[]>> sub = new LinkedHashMap<>();

        long num(int f) {
            Long x = v.get(f);
            return x == null ? 0 : x;
        }

        String str(int f) {
            String x = s.get(f);
            return x == null ? "" : x;
        }

        boolean bool(int f) {
            Boolean x = b.get(f);
            if (x != null) return x;
            Long n = v.get(f);
            return n != null && n != 0;
        }

        List<Long> ints(int f) {
            List<Long> x = iv.get(f);
            return x == null ? new ArrayList<Long>() : x;
        }

        List<byte[]> subs(int f) {
            List<byte[]> x = sub.get(f);
            return x == null ? new ArrayList<byte[]>() : x;
        }
    }

    private static Row read(byte[] buf) {
        Row row = new Row();
        Pb p = new Pb(buf);
        while (p.next()) {
            switch (p.wire) {
                case 0:
                    row.v.put(p.field, p.value);
                    break;
                case 1:
                case 5:
                    break;
                case 2:
                    List<byte[]> list = row.sub.get(p.field);
                    if (list == null) {
                        list = new ArrayList<>();
                        row.sub.put(p.field, list);
                    }
                    list.add(p.bytes());
                    break;
                default:
                    break;
            }
        }
        return row;
    }

    /** 服务端 clear_status → 存档里的状态码（与 haneoka 投影一致：2/3→10，4→20，5→30） */
    private static int status(long serverStatus) {
        switch ((int) serverStatus) {
            case 2: case 3: return 10;
            case 4: return 20;
            case 5: return 30;
            default: return 0;
        }
    }

    private static String ts(long epoch) {
        if (epoch <= 0) return "";
        SimpleDateFormat f = new SimpleDateFormat("MM/dd/yyyy HH:mm:ss", Locale.US);
        f.setTimeZone(TZ);
        return f.format(new Date(epoch * 1000L));
    }

    // ---------- 组装 ----------

    private static String toJson(byte[] playerData, byte[] limitation, String server) throws Exception {
        Pb p = new Pb(playerData);
        Map<Integer, Long> num = new LinkedHashMap<>();
        Map<Integer, List<Long>> numList = new LinkedHashMap<>();
        Map<Integer, List<byte[]>> msg = new LinkedHashMap<>();

        while (p.next()) {
            if (p.wire == 0) {
                num.put(p.field, p.value);
                add(numList, p.field, p.value);
            } else if (p.wire == 2) {
                byte[] raw = p.bytes();
                addMsg(msg, p.field, raw);
                if (p.field == 55 || p.field == 56) {
                    for (long v : new Pb(raw).varints()) add(numList, p.field, v);
                }
            }
        }

        JSONObject player = new JSONObject();

        // 档案标识
        byte[] profile = first(msg, 34);
        if (profile != null) {
            Row pr = read(profile);
            long pid = pr.num(6) > 0 ? pr.num(6) : pr.num(1);
            if (pid > 0) player.put("_profileId", String.valueOf(pid));
            if (pr.num(7) > 0) player.put("_favoriteMemberCardId", String.valueOf(pr.num(7)));
        }
        if (num.containsKey(9)) player.put("_exp", String.valueOf(num.get(9)));
        byte[] tutorial = first(msg, 53);
        if (tutorial != null && read(tutorial).num(1) > 0) {
            player.put("_tutorialFinishedAtUnixSeconds", String.valueOf(read(tutorial).num(1)));
        }
        byte[] comeback = first(msg, 37);
        if (comeback != null && read(comeback).num(2) > 0) {
            player.put("_comebackAtUnixSeconds", String.valueOf(read(comeback).num(2)));
        }

        // 道具
        JSONArray items = new JSONArray();
        for (byte[] raw : list(msg, 1)) {
            Row it = read(raw);
            long id = it.num(1), amount = it.num(2);
            if (id == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_masterId", String.valueOf(id));
            o.put("_count", String.valueOf(amount));
            o.put("_masterItemId", String.valueOf(id));
            o.put("_amount", String.valueOf(amount));
            items.put(o);
        }
        if (items.length() > 0) player.put("_items", items);

        // 成员卡 / 留影卡
        JSONArray cards = new JSONArray();
        for (byte[] raw : list(msg, 2)) {
            Row c = read(raw);
            if (c.num(2) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_masterId", String.valueOf(c.num(2)));
            o.put("_exp", String.valueOf(c.num(3)));
            o.put("_awakeCount", String.valueOf(c.num(4)));
            o.put("_rank", String.valueOf(c.num(5)));
            o.put("_liveSkillLevel", String.valueOf(c.num(7)));
            o.put("_performanceSkillLevel", String.valueOf(c.num(8)));
            cards.put(o);
        }
        if (cards.length() > 0) player.put("_memberCards", cards);

        JSONArray supports = new JSONArray();
        for (byte[] raw : list(msg, 3)) {
            Row c = read(raw);
            if (c.num(2) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_masterId", String.valueOf(c.num(2)));
            o.put("_exp", String.valueOf(c.num(3)));
            o.put("_rank", String.valueOf(c.num(5)));
            o.put("_duplicateCount", String.valueOf(c.num(7)));
            supports.put(o);
        }
        if (supports.length() > 0) player.put("_supportCards", supports);

        // 角色 / 羁绊 / 羁绊等级奖励
        JSONArray chars = new JSONArray();
        for (byte[] raw : list(msg, 12)) {
            Row c = read(raw);
            if (c.num(1) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_masterId", String.valueOf(c.num(1)));
            o.put("_exp", String.valueOf(c.num(2)));
            chars.put(o);
        }
        if (chars.length() > 0) player.put("_characters", chars);

        JSONArray friends = new JSONArray();
        for (byte[] raw : list(msg, 13)) {
            Row c = read(raw);
            if (c.num(1) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_masterId", String.valueOf(c.num(1)));
            o.put("_exp", String.valueOf(c.num(2)));
            friends.put(o);
        }
        if (friends.length() > 0) player.put("_characterFriendships", friends);

        JSONArray rankRewards = new JSONArray();
        for (byte[] raw : list(msg, 15)) {
            Row c = read(raw);
            if (c.num(1) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_characterFriendshipId", String.valueOf(c.num(1)));
            o.put("_characterFriendshipRankRewardId", String.valueOf(c.num(2)));
            rankRewards.put(o);
        }
        if (rankRewards.length() > 0) player.put("_characterFriendshipRankRewards", rankRewards);

        // 乐队道具
        JSONArray bandItems = new JSONArray();
        for (byte[] raw : list(msg, 8)) {
            Row c = read(raw);
            if (c.num(1) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_masterId", String.valueOf(c.num(1)));
            o.put("_level", String.valueOf(c.num(2)));
            bandItems.put(o);
        }
        if (bandItems.length() > 0) player.put("_bandItems", bandItems);

        // 编队
        JSONArray deckArr = new JSONArray();
        for (byte[] raw : list(msg, 4)) {
            Row d = read(raw);
            if (d.num(1) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_id", String.valueOf(d.num(1)));
            JSONArray members = new JSONArray(), sp = new JSONArray(), order = new JSONArray();
            for (byte[] cardRaw : d.subs(3)) {
                Row c = read(cardRaw);
                if (c.num(3) > 0) members.put(String.valueOf(c.num(3)));
                if (c.num(4) > 0) sp.put(String.valueOf(c.num(4)));
                order.put(String.valueOf(c.num(2)));
            }
            o.put("_memberCardIDs", members);
            o.put("_supportCardIDs", sp);
            o.put("_performanceOrderIndexes", order);
            deckArr.put(o);
        }
        if (deckArr.length() > 0) player.put("_decks", deckArr);

        // 已解锁乐曲
        JSONArray musics = new JSONArray();
        for (byte[] raw : list(msg, 20)) {
            Row m = read(raw);
            if (m.num(1) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_masterId", String.valueOf(m.num(1)));
            JSONArray fav = new JSONArray();
            fav.put(false).put(false).put(false);
            o.put("_favorites", fav);
            o.put("_unlockedStatus", "2");
            musics.put(o);
        }
        if (musics.length() > 0) player.put("_liveMusics", musics);

        // 成绩：一条乐曲一行，难度摊开到 _highScoreOnXxx / _xxxClearedStatus
        Map<Long, JSONObject> results = new LinkedHashMap<>();
        for (byte[] raw : list(msg, 10)) {
            Row s = read(raw);
            long music = s.num(3);
            if (music == 0 || s.num(5) != 1) continue;
            int diff = (int) s.num(4);
            if (diff < 1 || diff > 4) continue;
            JSONObject o = results.get(music);
            if (o == null) {
                o = new JSONObject();
                o.put("_mLiveMusicId", String.valueOf(music));
                o.put("_highScore", "0");
                for (String k : new String[]{"Easy", "Normal", "Hard", "Expert"}) {
                    o.put("_highScoreOn" + k, "0");
                }
                for (String k : new String[]{"Easy", "Normal", "Hard", "Expert"}) {
                    o.put("_" + k.toLowerCase(Locale.US) + "ClearedStatus", "0");
                }
                for (String k : new String[]{"ScoreSs", "ScoreS", "ScoreA", "ScoreB", "ScoreC"}) {
                    o.put("_received" + k + "Reward", false);
                }
                for (String k : new String[]{"Easy", "Normal", "Hard", "Expert"}) {
                    for (String part : new String[]{"Quarter", "Half", "ThreeQuarter", "Full"}) {
                        o.put("_received" + k + part + "ComboReward", false);
                    }
                }
                for (String k : new String[]{"Easy", "Normal", "Hard", "Expert"}) {
                    for (String part : new String[]{"Quarter", "Half", "ThreeQuarter", "Full"}) {
                        o.put("_received" + k + part + "ComboReward", false);
                    }
                }
                results.put(music, o);
            }
            String suffix = new String[]{"Easy", "Normal", "Hard", "Expert"}[diff - 1];
            o.put("_highScoreOn" + suffix, String.valueOf(s.num(1)));
            o.put("_" + suffix.toLowerCase(Locale.US) + "ClearedStatus", String.valueOf(status(s.num(2))));
            if (s.num(1) > o.optLong("_highScore", 0)) o.put("_highScore", String.valueOf(s.num(1)));
            if (s.num(1) > 0) {
                // 1.json 里另有 _hardHighScore/_expertHighScore 的同义键
                o.put("_" + suffix.toLowerCase(Locale.US) + "HighScore", String.valueOf(s.num(1)));
                o.put("_masterMusicId", String.valueOf(music));
            }
        }
        if (!results.isEmpty()) {
            JSONArray arr = new JSONArray();
            for (JSONObject o : results.values()) arr.put(o);
            player.put("_liveMusicResults", arr);
        }

        // 抽卡次数：按卡池聚合，商品记录进 _productRecords
        Map<Long, JSONObject> gachaRecords = new LinkedHashMap<>();
        for (byte[] raw : list(msg, 19)) {
            Row g = read(raw);
            long gachaId = g.num(4);
            if (gachaId == 0) continue;
            JSONObject rec = gachaRecords.get(gachaId);
            if (rec == null) {
                rec = new JSONObject();
                rec.put("_id", String.valueOf(gachaId));
                rec.put("_gachaPoint", "0");
                rec.put("_productRecords", new JSONArray());
                rec.put("_selectedPickUpItems", new JSONArray());
                gachaRecords.put(gachaId, rec);
            }
            JSONObject pr = new JSONObject();
            pr.put("_id", String.valueOf(g.num(1)));
            pr.put("_dateTime", ts(g.num(3)));
            pr.put("_consumedCount", String.valueOf(g.num(2)));
            rec.getJSONArray("_productRecords").put(pr);
        }
        for (byte[] raw : list(msg, 22)) {
            Row gp = read(raw);
            JSONObject rec = gachaRecords.get(gp.num(1));
            if (rec != null) rec.put("_gachaPoint", String.valueOf(gp.num(2)));
        }
        if (!gachaRecords.isEmpty()) {
            java.util.List<Long> keys = new ArrayList<>(gachaRecords.keySet());
            java.util.Collections.sort(keys);
            JSONArray arr = new JSONArray();
            for (Long k : keys) arr.put(gachaRecords.get(k));
            player.put("_gachaRecords", arr);
        }

        // 任务：_state 4=已领取，3=已完成未领，2=进行中
        byte[] missionData = first(msg, 24);
        if (missionData != null) {
            Row md = read(missionData);
            JSONArray normal = missions(md.subs(2)), limited = missions(md.subs(3));
            if (normal.length() > 0) player.put("_normalMissions", normal);
            if (limited.length() > 0) player.put("_limitedMissions", limited);
            JSONArray charMissions = new JSONArray();
            for (byte[] raw : md.subs(4)) {
                Row cm = read(raw);
                if (cm.num(1) == 0) continue;
                JSONObject o = new JSONObject();
                o.put("_characterId", String.valueOf(cm.num(1)));
                JSONArray ids = new JSONArray();
                for (long id : new Pb(raw).varints()) ids.put(String.valueOf(id));
                o.put("_missions", ids);
                charMissions.put(o);
            }
            if (charMissions.length() > 0) player.put("_characterMissions", charMissions);

            // 任务计数原样落 _missionCounters（存档规范键，元素 _missionType/_param1/_param2/_progress）。
            // 乐曲演奏/完成次数就在这里：type 81 = 单曲累计，type 108 = 单曲分难度（_param2 = 1..4）。
            JSONArray counters = new JSONArray();
            for (byte[] raw : md.subs(1)) {
                Row c = read(raw);
                if (c.num(1) == 0) continue;
                JSONObject o = new JSONObject();
                o.put("_missionType", String.valueOf(c.num(1)));
                o.put("_param1", String.valueOf(c.num(2)));
                o.put("_param2", String.valueOf(c.num(3)));
                o.put("_progress", String.valueOf(c.num(4)));
                counters.put(o);
            }
            if (counters.length() > 0) player.put("_missionCounters", counters);
        }

        // 兑换所计数
        JSONArray exchange = new JSONArray();
        for (byte[] raw : list(msg, 21)) {
            Row e = read(raw);
            if (e.num(1) == 0) continue;
            JSONObject counter = new JSONObject();
            counter.put("_resetType", "1");
            counter.put("_count", String.valueOf(e.num(2)));
            counter.put("_lastUpdateTimeStr", ts(e.num(3)));
            JSONObject o = new JSONObject();
            o.put("_productId", String.valueOf(e.num(1)));
            o.put("_timeResettableCounter", counter);
            exchange.put(o);
        }
        if (exchange.length() > 0) {
            JSONObject root = new JSONObject();
            root.put("_products", exchange);
            player.put("_exchange", root);
        }

        // 贴纸 / 场景 / 引导 / 解锁 / 排序
        JSONArray stampArr = new JSONArray();
        for (byte[] raw : list(msg, 27)) {
            Row st = read(raw);
            if (st.num(1) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_masterStampId", String.valueOf(st.num(1)));
            stampArr.put(o);
        }
        if (stampArr.length() > 0) player.put("_stamps", stampArr);

        JSONArray spotArr = new JSONArray();
        for (byte[] raw : list(msg, 57)) {
            Row sp = read(raw);
            if (sp.num(1) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_spotId", String.valueOf(sp.num(1)));
            o.put("_viewed", false);
            spotArr.put(o);
        }
        if (spotArr.length() > 0) player.put("_spots", spotArr);

        JSONArray helpArr = new JSONArray();
        for (byte[] raw : list(msg, 33)) {
            Row h = read(raw);
            if (h.num(1) > 0) helpArr.put(String.valueOf(h.num(1)));
        }
        if (helpArr.length() > 0) player.put("_shownCarouselHelpIds", helpArr);

        JSONArray unlockArr = new JSONArray();
        for (byte[] raw : list(msg, 39)) {
            Row u = read(raw);
            if (u.num(1) > 0) unlockArr.put(String.valueOf(u.num(1)));
        }
        if (unlockArr.length() > 0) player.put("_shownContentUnlockIds", unlockArr);

        JSONArray orderArr = new JSONArray();
        for (long id : numListOf(numList, 55)) orderArr.put(String.valueOf(id));
        if (orderArr.length() > 0) player.put("_profileCharacterOrderIds", orderArr);

        JSONArray favSpotArr = new JSONArray();
        for (long id : numListOf(numList, 56)) favSpotArr.put(String.valueOf(id));
        if (favSpotArr.length() > 0) player.put("_favoriteSpotIds", favSpotArr);

        // 账号限制（响应字段 3）
        if (limitation != null) {
            Row l = read(limitation);
            JSONObject o = new JSONObject();
            o.put("_isOpenedBanBilling", false);
            o.put("_limitationType", String.valueOf(l.num(1)));
            o.put("_limitationId", String.valueOf(l.num(3)));
            player.put("_limitation", o);
        }

        // 回忆（Memory）解锁状态
        byte[] memory = first(msg, 49);
        if (memory != null) {
            Row m = read(memory);
            JSONObject o = new JSONObject();
            JSONArray groups = new JSONArray(), members = new JSONArray(), memSupports = new JSONArray();
            for (byte[] raw : m.subs(1)) {
                Row g = read(raw);
                if (g.num(1) > 0) groups.put(String.valueOf(g.num(1)));
            }
            for (byte[] raw : m.subs(2)) {
                Row g = read(raw);
                if (g.num(1) == 0) continue;
                JSONObject e = new JSONObject();
                e.put("_id", String.valueOf(g.num(1)));
                e.put("_unlocked", false);
                members.put(e);
            }
            for (byte[] raw : m.subs(3)) {
                Row g = read(raw);
                if (g.num(1) == 0) continue;
                JSONObject e = new JSONObject();
                e.put("_id", String.valueOf(g.num(1)));
                e.put("_unlocked", false);
                memSupports.put(e);
            }
            o.put("_musicGroups", groups);
            o.put("_members", members);
            o.put("_supports", memSupports);
            player.put("_memory", o);
        }

        // 皮肤（解锁即全部）
        addSkin(player, msg, 29, "_liveLaneSkins");
        addSkin(player, msg, 30, "_liveNoteSkins");
        addSkin(player, msg, 31, "_liveNoteEffectSkins");
        addSkin(player, msg, 32, "_liveNoteSeGroups");

        // 剧情记录：两种来源合成一个数组，_type 区分
        JSONArray storyArr = new JSONArray();
        appendStories(storyArr, list(msg, 16), "1");
        appendStories(storyArr, list(msg, 17), "2");
        if (storyArr.length() > 0) player.put("_storyEpisodeRecords", storyArr);

        // 活动 / 挑战
        JSONArray eventArr = new JSONArray();
        for (byte[] raw : list(msg, 25)) {
            Row e = read(raw);
            if (e.num(1) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_masterId", String.valueOf(e.num(1)));
            o.put("_eventPointCount", String.valueOf(e.num(2)));
            o.put("_rankingCount", "0");
            eventArr.put(o);
        }
        if (eventArr.length() > 0) player.put("_events", eventArr);

        JSONArray challengeArr = new JSONArray();
        for (byte[] raw : list(msg, 41)) {
            Row c = read(raw);
            if (c.num(1) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_eventId", String.valueOf(c.num(1)));
            o.put("_challengePointCount", String.valueOf(c.num(2)));
            o.put("_musicHighScores", new JSONArray());
            challengeArr.put(o);
        }
        if (challengeArr.length() > 0) player.put("_challengeLives", challengeArr);

        // 体力 / 跳过券 / VIP / 月卡
        byte[] boost = first(msg, 7);
        if (boost != null) {
            Row b = read(boost);
            JSONObject o = new JSONObject();
            o.put("_liveBoostCount", String.valueOf(b.num(1)));
            o.put("_lastRecoveredAt", ts(b.num(2)));
            o.put("_liveBoostConsumeCount", String.valueOf(b.num(4)));
            o.put("_useConsumeAll", false);
            JSONObject consume = new JSONObject();
            consume.put("_resetType", "2");
            consume.put("_count", String.valueOf(b.num(4)));
            consume.put("_lastUpdateTimeStr", ts(b.num(5)));
            o.put("_consumeAllCounter", consume);
            o.put("_dailyAdViewCount", String.valueOf(b.num(3)));
            player.put("_liveBoost", o);
        }
        byte[] skip = first(msg, 18);
        if (skip != null) {
            Row s = read(skip);
            JSONObject counter = new JSONObject();
            counter.put("_resetType", "2");
            counter.put("_count", String.valueOf(s.num(1)));
            counter.put("_lastUpdateTimeStr", ts(s.num(2)));
            JSONObject o = new JSONObject();
            o.put("_lastUpdateAt", ts(s.num(2)));
            o.put("_dailyCounter", counter);
            player.put("_liveSkip", o);
        }
        byte[] vip = first(msg, 50);
        if (vip != null) {
            Row v = read(vip);
            JSONObject o = new JSONObject();
            o.put("_rank", String.valueOf(v.num(7)));
            o.put("_point", String.valueOf(v.num(1)));
            player.put("_vip", o);
        }
        List<byte[]> passes = list(msg, 52);
        if (!passes.isEmpty()) {
            JSONArray arr = new JSONArray();
            for (byte[] raw : passes) {
                Row m = read(raw);
                if (m.num(1) == 0) continue;
                JSONObject o = new JSONObject();
                o.put("_monthlyPassId", String.valueOf(m.num(1)));
                o.put("_purchasedAt", String.valueOf(m.num(2)));
                o.put("_expireAt", String.valueOf(m.num(3)));
                o.put("_lastDailyRewardDayNumber", String.valueOf(m.num(4)));
                o.put("_groupPurchaseCount", String.valueOf(m.num(5)));
                o.put("_freeGachaUsedAt", String.valueOf(m.num(6)));
                o.put("_isExtensionPurchased", m.bool(7));
                arr.put(o);
            }
            JSONObject o = new JSONObject();
            o.put("_passes", arr);
            player.put("_monthlyPass", o);
        }

        // 严格按 1.json 的键顺序与类型输出：缺的段给空数组 / 空对象 / "0"，结构与规范一致
        JSONObject ordered = new JSONObject();
        for (String k : ALL_KEYS) {
            Object v = player.opt(k);
            ordered.put(k, v == null ? defaultFor(k) : v);
            if ("_characterMissions".equals(k) && player.has("_missionCounters")) {
                ordered.put("_missionCounters", player.get("_missionCounters"));
            }
        }
        for (java.util.Iterator<String> it = player.keys(); it.hasNext(); ) {
            String k = it.next();
            if (!ordered.has(k)) ordered.put(k, player.get(k));
        }

        JSONObject root = new JSONObject();
        root.put("schema", "haneoka-game-save-v1");
        root.put("server", server == null || server.isEmpty() ? "intl" : server);
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        iso.setTimeZone(TZ);
        root.put("savedAt", iso.format(new Date()));
        root.put("player", ordered);
        root.put("settings", new JSONObject());
        root.put("persist", new JSONObject());
        root.put("permanent", new JSONObject());
        return root.toString(2);
    }

    private static final List<String> DICT_KEYS = java.util.Arrays.asList(
            "_limitation", "_playerSeasonPass", "_lastLiveDeck", "_liveBoost", "_exchange", "_shop",
            "_liveSkip", "_monthlyPass", "_memory", "_offlineBonus", "_noticeRead", "_presentBox",
            "_playerRankUpData", "_vip");

    private static final List<String> INT_KEYS = java.util.Arrays.asList(
            "_favoriteCount", "_profileId", "_favoriteMemberCardId", "_lastLiveDeckLeaderMemberCardId",
            "_multiBattleConsecutiveWinCount", "_comebackAtUnixSeconds", "_tutorialFinishedAtUnixSeconds",
            "_exp");

    private static Object defaultFor(String key) {
        if (DICT_KEYS.contains(key)) return new JSONObject();
        if (INT_KEYS.contains(key)) return "0";
        return new JSONArray();
    }

    private static void addSkin(JSONObject player, Map<Integer, List<byte[]>> msg, int field, String key)
            throws Exception {
        JSONArray arr = new JSONArray();
        for (byte[] raw : list(msg, field)) {
            Row s = read(raw);
            if (s.num(1) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_masterId", String.valueOf(s.num(1)));
            o.put("_unlocked", true);
            arr.put(o);
        }
        if (arr.length() > 0) player.put(key, arr);
    }

    private static void add(Map<Integer, List<Long>> map, int key, long v) {
        List<Long> l = map.get(key);
        if (l == null) {
            l = new ArrayList<>();
            map.put(key, l);
        }
        l.add(v);
    }

    private static void addMsg(Map<Integer, List<byte[]>> map, int key, byte[] v) {
        List<byte[]> l = map.get(key);
        if (l == null) {
            l = new ArrayList<>();
            map.put(key, l);
        }
        l.add(v);
    }

    private static byte[] first(Map<Integer, List<byte[]>> map, int field) {
        List<byte[]> l = map.get(field);
        return l == null || l.isEmpty() ? null : l.get(0);
    }

    private static List<Long> numListOf(Map<Integer, List<Long>> map, int field) {
        List<Long> l = map.get(field);
        return l == null ? new ArrayList<Long>() : l;
    }

    /** 1.json 的全部 62 个 player 键，按其原有顺序输出 */
    private static final String[] ALL_KEYS = {
            "_favoriteCount", "_limitation", "_playerSeasonPass", "_profileId", "_favoriteMemberCardId",
            "_lastLiveDeckLeaderMemberCardId", "_lastLiveDeck", "_profileCharacterOrderIds", "_items",
            "_characters", "_characterFriendships", "_characterFriendshipRankRewards", "_memberCards",
            "_supportCards", "_decks", "_normalMissions", "_limitedMissions", "_characterMissions",
            "_circleMissions", "_liveBoost", "_bandItems", "_storyEpisodeRecords", "_liveMusics",
            "_liveMusicResults", "_topHighScoreRatings", "_gachaRecords", "_multiBattleConsecutiveWinCount",
            "_exchange", "_receivableLoginBonuses", "_stamps", "_stampHistories", "_stampFavorites", "_shop",
            "_liveSkip", "_monthlyPass", "_liveLaneSkins", "_liveNoteSkins", "_liveNoteEffectSkins",
            "_liveNoteSeGroups", "_optionDataBytes", "_spots", "_favoriteSpotIds", "_shownCarouselHelpIds",
            "_shownContentUnlockIds", "_localNotifications", "_memory", "_offlineBonus", "_challengeMusics",
            "_events", "_challengeLives", "_tryEvents", "_playerProfileCards", "_missionLiveStages",
            "_comebackAtUnixSeconds", "_tutorialFinishedAtUnixSeconds", "_unlockedCostumes", "_currentCostumes",
            "_noticeRead", "_presentBox", "_exp", "_playerRankUpData", "_vip",
    };

    private static JSONArray missions(List<byte[]> rows) throws Exception {
        JSONArray arr = new JSONArray();
        for (byte[] raw : rows) {
            Row m = read(raw);
            long id = m.num(1);
            if (id == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_masterId", String.valueOf(id));
            int state;
            if (m.bool(4)) state = 4;
            else if (m.bool(3)) state = 3;
            else state = 2;
            o.put("_state", String.valueOf(state));
            o.put("_startCount", String.valueOf(m.num(2)));
            if (m.num(5) > 0) o.put("_startAtUnixTime", String.valueOf(m.num(5)));
            arr.put(o);
        }
        return arr;
    }

    private static void appendStories(JSONArray out, List<byte[]> rows, String type) throws Exception {
        for (byte[] raw : rows) {
            Row s = read(raw);
            if (s.num(1) == 0) continue;
            JSONObject o = new JSONObject();
            o.put("_type", type);
            o.put("_id", String.valueOf(s.num(1)));
            if (s.num(3) > 0) o.put("_dateTime", ts(s.num(3)));
            o.put("_skipped", s.bool(2));
            out.put(o);
        }
    }

    private static List<byte[]> list(Map<Integer, List<byte[]>> map, int field) {
        List<byte[]> l = map.get(field);
        return l == null ? new ArrayList<byte[]>() : l;
    }

    /** 导出摘要（给界面提示）：抽卡历史给条数/产物数/卡池数，存档给 player 段数 */
    public static String summary(String json) {
        try {
            JSONObject root = new JSONObject(json);
            JSONArray batches = root.optJSONArray("batches");
            if (batches != null) {
                int prizes = 0;
                java.util.Set<String> pools = new java.util.HashSet<>();
                for (int i = 0; i < batches.length(); i++) {
                    JSONObject b = batches.optJSONObject(i);
                    if (b == null) continue;
                    pools.add(b.optString("poolId"));
                    JSONArray pz = b.optJSONArray("prizes");
                    if (pz != null) prizes += pz.length();
                }
                return "抽卡 " + batches.length() + " 条 / 产物 " + prizes + " 个 · 卡池 " + pools.size();
            }
            JSONObject player = root.optJSONObject("player");
            return player == null ? "" : player.length() + " 段";
        } catch (Exception e) {
            return "";
        }
    }

    private SaveExport() { }
}
