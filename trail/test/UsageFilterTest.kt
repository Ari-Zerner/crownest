import com.arizerner.crownest.trail.UsageFilter
import org.json.JSONObject

fun ok(c: Boolean, what: String) = check(c) { what }

fun main() {
    val ping = """{"client_info":{"os":"Android"},
      "events":[
        {"category":"events","name":"opened_link","extra":{"mode":"NORMAL"}},
        {"category":"events","name":"opened_link","extra":{"mode":"PRIVATE"}},
        {"category":"history","name":"opened_item","extra":{"is_private":"true"}},
        {"category":"history","name":"opened_item","extra":{"is_private":"false"}},
        {"category":"tabs_tray","name":"private_mode_tapped"},
        {"category":"toolbar","name":"button_tapped","extra":{"item":"menu"}}],
      "metrics":{
        "counter":{"events.normal_and_private_uri_count":5,"events.total_uri_count":9},
        "string":{"rust_component_errors.details":"Error sending request: https://x","search.default_engine_for_private.name":"default","preferences.user_theme":"system"},
        "string_list":{"rust_component_errors.breadcrumbs":["a"]},
        "text":{"some.text":"free text"},
        "labeled_counter":{"metrics.search_count":{"google.widget":1,"google.private":2}}}}"""
    val out = JSONObject(UsageFilter.clean(ping))
    val ev = out.getJSONArray("events")
    ok(ev.length() == 3, "kept 3 events, got ${ev.length()}: $ev")
    ok(!ev.toString().contains("PRIVATE") && !ev.toString().contains("\"true\"") && !ev.toString().contains("private_mode"), "private events gone")
    val m = out.getJSONObject("metrics")
    ok(!m.getJSONObject("counter").has("events.normal_and_private_uri_count") && m.getJSONObject("counter").has("events.total_uri_count"), "counters")
    ok(m.getJSONObject("string").keys().asSequence().toList() == listOf("preferences.user_theme"), "strings: ${m.getJSONObject("string")}")
    ok(!m.getJSONObject("string_list").has("rust_component_errors.breadcrumbs"), "breadcrumbs gone")
    ok(!m.has("text"), "text gone")
    ok(m.getJSONObject("labeled_counter").getJSONObject("metrics.search_count").toString() == """{"google.widget":1}""", "labels")
    ok(out.getJSONObject("client_info").getString("os") == "Android", "rest kept")
    println("usage filter: ok")
}
