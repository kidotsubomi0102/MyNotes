package com.yinji.my;

import java.util.ArrayList;
import java.util.List;

/**
 * 抽卡历史：app.gacha.GachaService/History 响应解析。
 * 新版本返回 execution_history（含时间/卡池/产物），旧版本只有 history（单条产物，无时间）。
 */
public final class Gacha {

    public final List<Record> records = new ArrayList<>();
    /** 旧版 history 条数（无卡池与时间，只能作为补充） */
    public int legacyCount;

    public static final class Record {
        public long gachaId, productId, executedAt;
        public int freeGem, paidGem, ticket;
        public final List<Long> prizeIds = new ArrayList<>();
        public final List<Boolean> converted = new ArrayList<>();

        /** 幂等键：同一抽卡记录在重复同步时必须落成同一行 */
        public String signature() {
            StringBuilder sb = new StringBuilder();
            sb.append(gachaId).append(':').append(productId).append(':').append(executedAt).append(':');
            for (Long id : prizeIds) sb.append(id).append(',');
            return sb.toString();
        }
    }

    public static Gacha parse(byte[] raw) {
        byte[] body = Pb.unframe(raw);
        Gacha g = new Gacha();
        Pb r = new Pb(body);
        while (r.next()) {
            if (r.wire != 2) continue;
            if (r.field == 1) {
                g.legacyCount++;
            } else if (r.field == 2) {
                Record rec = new Record();
                Pb s = r.sub();
                while (s.next()) {
                    switch (s.field) {
                        case 1: rec.gachaId = s.value; break;
                        case 2: rec.productId = s.value; break;
                        case 3: rec.freeGem = s.int32(); break;
                        case 4: rec.paidGem = s.int32(); break;
                        case 5: rec.ticket = s.int32(); break;
                        case 6: rec.executedAt = s.value; break;
                        case 7: {
                            long prizeId = 0;
                            boolean conv = false;
                            Pb p = s.sub();
                            while (p.next()) {
                                if (p.field == 1) prizeId = p.value;
                                else if (p.field == 2) conv = p.bool();
                            }
                            rec.prizeIds.add(prizeId);
                            rec.converted.add(conv);
                            break;
                        }
                    }
                }
                g.records.add(rec);
            }
        }
        return g;
    }

    public int prizeCount() {
        int n = 0;
        for (Record r : records) n += r.prizeIds.size();
        return n;
    }
}
