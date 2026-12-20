package com.xy.promisepromise.local;

import android.content.Context;

import com.xy.promisepromise.engine.Clock;
import com.xy.promisepromise.engine.RuleException;
import com.xy.promisepromise.engine.SystemClock;
import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.JsonWriter;

import java.util.Map;

/**
 * 本地引擎门面：加载/保存本机状态、惰性日切、惰性结算，并把请求路由到 LocalEndpoints。
 * 全部操作在 LocalStore.LOCK 内串行执行，写失败不落盘（事务语义与服务端 withState 一致）。
 */
public final class LocalEngine {

    private final LocalStore store;
    private final LocalEndpoints endpoints;

    public LocalEngine(Context context) {
        this(new SystemClock(), new LocalStore(context));
    }

    public LocalEngine(Clock clock, LocalStore store) {
        this.store = store;
        this.endpoints = new LocalEndpoints(clock);
    }

    public LocalEndpoints endpoints() {
        return endpoints;
    }

    public LocalStore store() {
        return store;
    }

    public Map<String, Object> request(String method, String path, Object body) {
        synchronized (LocalStore.LOCK) {
            Map<String, Object> base = store.loadState();
            boolean created = false;
            if (base == null) {
                base = endpoints.rules().createInitialState();
                created = true;
            }
            boolean dirty = endpoints.rules().ensureCurrentDay(base);
            if (endpoints.timer().settleIfDue(base)) dirty = true;
            if (created || dirty) store.saveState(base);
            String baseJson = JsonWriter.write(base);

            Map<String, Object> work = Values.deepCopyMap(base);
            Map<String, Object> res = endpoints.handle(method, path, body, work);
            endpoints.rules().refreshTodayRecord(work);
            // 只在状态确实变化时落盘：计时轮询每秒一次，无变化不写存储
            if (!JsonWriter.write(work).equals(baseJson)) store.saveState(work);
            return res;
        }
    }
}
