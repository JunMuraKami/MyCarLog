package jp.mycarlog.app;


import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Log page for fuel or maintenance: list past records, edit them, add new ones. */
public class LogActivity extends ThemedActivity {
    public static final String EXTRA_MODE = "mode";
    public static final int MODE_FUEL = 0, MODE_SERVICE = 1, MODE_EXPENSE = 2;

    private Store store;
    private int mode;
    private int view = 0; // fuel only: 0 records, 1 monthly totals, 2 yearly totals
    private final List<Button> tabs = new ArrayList<>();
    private boolean reloadOnReturn;
    private TextView summary;
    private BaseAdapter adapter;
    private final List<Object> shown = new ArrayList<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        mode = getIntent().getIntExtra(EXTRA_MODE, MODE_FUEL);
        store = new Store(this);
        setTitle((mode == MODE_FUEL ? "給油ログ" : mode == MODE_SERVICE ? "整備ログ" : "費用ログ")
                + " - " + store.vehicle().name);
        final int pad = dp(16);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(pal.bg);

        summary = new TextView(this);
        summary.setTextSize(14);
        summary.setPadding(pad, dp(10), pad, dp(10));
        summary.setBackground(shape(pal.accentBg, 16));
        summary.setTextColor(pal.text);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(dp(12), dp(4), dp(12), dp(4));
        root.addView(summary, slp);

        if (mode != MODE_SERVICE) {
            LinearLayout bar = new LinearLayout(this);
            bar.setPadding(dp(8), dp(4), dp(8), 0);
            String[] names = mode == MODE_FUEL ? new String[]{ "履歴", "月別", "年別" }
                    : new String[]{ "履歴", "年別" };
            for (int k = 0; k < names.length; k++) {
                final int target = k;
                Button tb = new Button(this);
                tb.setText(names[k]);
                tb.setOnClickListener(v -> {
                    view = target;
                    refresh();
                });
                tabs.add(tb);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(42), 1f);
                tlp.setMargins(dp(4), dp(4), dp(4), dp(4));
                bar.addView(tb, tlp);
            }
            root.addView(bar);
        }

        ListView list = new ListView(this);
        adapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int i) { return shown.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View v, ViewGroup p) {
                TextView t = new TextView(LogActivity.this);
                t.setPadding(pad, dp(10), pad, dp(10));
                t.setTextSize(15);
                t.setTextColor(pal.gray);
                Object o = shown.get(i);
                if (o instanceof String) {
                    t.setText((String) o);
                } else if (o instanceof FuelStats.Period) {
                    FuelStats.Period q = (FuelStats.Period) o;
                    String l2 = q.line2();
                    String head = view == 1 ? q.key.replace("-", "年") + "月" : q.key + "年";
                    t.setText(head + "\n" + q.line1() + (l2.isEmpty() ? "" : "\n" + l2));
                } else {
                    t.setText(o instanceof Fill ? fillText((Fill) o)
                            : o instanceof Expense ? expenseText((Expense) o) : serviceText((Service) o));
                }
                return t;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((a, v, i, id) -> {
            Object o = shown.get(i);
            if (o instanceof Fill) editFill((Fill) o);
            else if (o instanceof Service) editService((Service) o);
            else if (o instanceof Expense) editExpense((Expense) o);
        });
        TextView empty = new TextView(this);
        empty.setText("記録がありません。下のボタンから追加してください。");
        empty.setPadding(pad, pad, pad, pad);
        list.setEmptyView(empty);
        FrameLayout area = new FrameLayout(this); // keeps the add button at the bottom when empty
        area.addView(empty);
        area.addView(list);
        root.addView(area, new LinearLayout.LayoutParams(-1, 0, 1f));

        Button add = new Button(this);
        add.setText(mode == MODE_FUEL ? "＋ 給油を記録" : mode == MODE_SERVICE ? "＋ 整備を記録" : "＋ 費用を記録");
        add.setTextSize(16);
        pill(add, true);
        add.setOnClickListener(v -> {
            if (mode == MODE_FUEL) editFill(null);
            else if (mode == MODE_SERVICE) editService(null);
            else editExpense(null);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(56));
        lp.setMargins(dp(12), dp(4), dp(12), dp(12));
        root.addView(add, lp);

        if (mode == MODE_SERVICE)
            setContentView(screen(true, R.drawable.ic_settings, "整備項目の設定",
                    () -> {
                        reloadOnReturn = true;
                        startActivity(new android.content.Intent(this, ServiceTypesActivity.class));
                    }, root));
        else setContentView(screen(true, 0, null, null, root));
        refresh();
    }

    /**
     * Back from the item settings: reload so the editor offers the changed items. Not on every
     * restart: an open editor dialog holds a record of the current store, and would save into nothing.
     */
    @Override protected void onRestart() {
        super.onRestart();
        if (!reloadOnReturn) return;
        reloadOnReturn = false;
        store = new Store(this);
        refresh();
    }

    private void refresh() {
        shown.clear();
        if (mode == MODE_FUEL) {
            for (int k = 0; k < tabs.size(); k++) pill(tabs.get(k), k == view);
            if (view == 0) {
                List<Fill> f = new ArrayList<>(store.fills);
                Collections.reverse(f); // newest first
                shown.addAll(f);
            } else {
                shown.addAll(FuelStats.compute(store.fills, view == 1));
            }
            double liters = 0;
            for (Fill f : store.fills) liters += f.liters;
            summary.setText(String.format(Locale.JAPAN, "合計: %.2f L ・ ¥%,.0f(%d回)",
                    liters, store.totalCost(), store.fills.size()));
        } else if (mode == MODE_EXPENSE) {
            for (int k = 0; k < tabs.size(); k++) pill(tabs.get(k), k == view);
            if (view == 0) shown.addAll(store.expenses);
            else shown.addAll(expenseYears());
            summary.setText(String.format(Locale.JAPAN, "総費用: ¥%,.0f(%d件)",
                    store.expenseCost(), store.expenses.size()));
        } else {
            shown.addAll(store.services);
            summary.setText(String.format(Locale.JAPAN, "総整備費用: ¥%,.0f(%d件)",
                    store.serviceCost(), store.services.size()));
        }
        adapter.notifyDataSetChanged();
    }

    private String fillText(Fill f) {
        String eco = f.economy > 0 ? String.format(Locale.JAPAN, "%.2f km/L", f.economy)
                : (f.full ? "-" : "-- km/L (Not FULL)");
        return String.format(Locale.JAPAN,
                "%s   %,.0f km\n%.2f L  /  ¥%,.0f  /  ¥%.0f/L\n燃費: %s",
                f.date, f.odo, f.liters, f.cost,
                f.liters > 0 ? f.cost / f.liters : 0, eco);
    }

    private String expenseText(Expense e) {
        String t = String.format(Locale.JAPAN, "%s   %s\n¥%,.0f", e.date, e.category, e.cost);
        if (!e.memo.trim().isEmpty()) t += "\n" + e.memo.trim();
        return t;
    }

    /** One text block per year (newest first): total and per-category amounts. */
    private List<String> expenseYears() {
        java.util.Map<String, double[]> byYear = new java.util.TreeMap<>(Collections.reverseOrder());
        java.util.Map<String, java.util.Map<String, Double>> cats = new java.util.HashMap<>();
        for (Expense e : store.expenses) {
            String y = e.date.substring(0, 4);
            byYear.computeIfAbsent(y, k -> new double[2]);
            byYear.get(y)[0] += e.cost;
            byYear.get(y)[1]++;
            cats.computeIfAbsent(y, k -> new java.util.LinkedHashMap<>()).merge(e.category, e.cost, Double::sum);
        }
        List<String> out = new ArrayList<>();
        for (java.util.Map.Entry<String, double[]> en : byYear.entrySet()) {
            StringBuilder sb = new StringBuilder(String.format(Locale.JAPAN, "%s年\n%d件 ・ ¥%,.0f",
                    en.getKey(), (int) en.getValue()[1], en.getValue()[0]));
            List<String> parts = new ArrayList<>();
            for (java.util.Map.Entry<String, Double> c : cats.get(en.getKey()).entrySet())
                parts.add(String.format(Locale.JAPAN, "%s ¥%,.0f", c.getKey(), c.getValue()));
            sb.append("\n").append(String.join(" ・ ", parts));
            out.add(sb.toString());
        }
        return out;
    }

    private String serviceText(Service s) {
        StringBuilder sb = new StringBuilder(String.format(Locale.JAPAN,
                "%s   %s\n%,.0f km  /  ¥%,.0f", s.date, s.label(), s.odo, s.cost));
        if (!s.memo.trim().isEmpty() && !Service.OTHER.equals(s.type)) sb.append("\n").append(s.memo.trim());
        List<String> next = new ArrayList<>();
        if (s.intervalKm > 0) next.add(String.format(Locale.JAPAN, "%,.0f km", s.nextOdo()));
        if (s.intervalMonths > 0) next.add(s.nextDate().toString());
        if (!next.isEmpty())
            sb.append("\n次回: ").append(String.join(" / ", next))
                    .append(store.isLatest(s) ? "" : "(実施済み)");
        return sb.toString();
    }

    // ---- editor building blocks ----

    private static String num(double d) {
        return d == Math.floor(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    private LinearLayout dialogBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), 0, dp(20), 0);
        return box;
    }

    /** Date chosen with a calendar picker (no typing); returns a 1-element holder. */
    private String[] datePicker(LinearLayout box, String initial) {
        Ui.label(this, box, "日付");
        final String[] date = { initial != null ? initial : LocalDate.now().toString() };
        final Button btn = new Button(this);
        btn.setText("📅  " + date[0]);
        btn.setTextSize(16);
        btn.setOnClickListener(v -> {
            LocalDate d = LocalDate.parse(date[0]);
            new DatePickerDialog(this, (dp, y, m, dd) -> {
                date[0] = LocalDate.of(y, m + 1, dd).toString();
                btn.setText("📅  " + date[0]);
            }, d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth()).show();
        });
        box.addView(btn);
        return date;
    }

    private void showDialog(String title, LinearLayout box, Runnable onDelete, Runnable onSave) {
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        AlertDialog.Builder d = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(sv)
                .setNegativeButton("キャンセル", null)
                .setPositiveButton("保存", null);
        if (onDelete != null) d.setNeutralButton("削除", (x, w) -> new AlertDialog.Builder(this)
                .setMessage("この記録を削除しますか?")
                .setNegativeButton("いいえ", null)
                .setPositiveButton("削除", (y, z) -> {
                    onDelete.run();
                    store.save();
                    refresh();
                })
                .show());
        final AlertDialog dlg = d.create();
        Ui.keepButtonsAboveKeyboard(dlg);
        dlg.show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                onSave.run();
                store.save();
                refresh();
                dlg.dismiss();
            } catch (NumberFormatException ex) {
                Toast.makeText(this, "数値を正しく入力してください", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private String defaultOdo() {
        double cur = store.currentOdo();
        return cur > 0 ? num(cur) : "";
    }

    // ---- editors ----

    /** Number text with at most `dec` decimals and no trailing zeros ("." as the separator). */
    private static String trim(double v, int dec) {
        String s = String.format(Locale.US, "%." + dec + "f", v);
        if (s.contains(".")) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    private static double valueOf(EditText e) {
        try {
            return Double.parseDouble(e.getText().toString().trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /**
     * Liters, unit price and cost: once two of them are entered, the third is filled in.
     * The two fields edited most recently are the inputs; the remaining one is computed.
     * When editing an existing record (all three filled), the unit price stays fixed.
     */
    private void bindFuelCalc(final EditText liters, final EditText price, final EditText cost) {
        final EditText[] all = { liters, price, cost };
        final List<EditText> recent = new ArrayList<>();
        final boolean[] busy = { false };
        for (final EditText e : all) {
            e.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                public void onTextChanged(CharSequence s, int a, int b, int c) { }
                public void afterTextChanged(Editable s) {
                    if (busy[0]) return;
                    recent.remove(e);
                    if (valueOf(e) > 0) recent.add(0, e);
                    EditText target = null;
                    if (recent.size() >= 2) {
                        for (EditText x : all) if (x != recent.get(0) && x != recent.get(1)) target = x;
                    } else if (recent.size() == 1 && valueOf(liters) > 0 && valueOf(price) > 0
                            && valueOf(cost) > 0) {
                        target = (e == cost) ? liters : cost;
                    }
                    if (target == null) return;
                    double l = valueOf(liters), p = valueOf(price), c = valueOf(cost);
                    String out;
                    if (target == cost) out = trim(Math.round(l * p), 0);
                    else if (target == price) out = trim(c / l, 1);
                    else out = trim(c / p, 2);
                    busy[0] = true;
                    target.setText(out);
                    busy[0] = false;
                }
            });
        }
    }

    private void editFill(final Fill edit) {
        LinearLayout box = dialogBox();
        String[] date = datePicker(box, edit != null ? edit.date : null);
        EditText odo = Ui.numField(this, box, "総走行距離 (km)", edit != null ? num(edit.odo) : defaultOdo());
        EditText liters = Ui.numField(this, box, "給油量 (L)", edit != null ? num(edit.liters) : "");
        EditText price = Ui.numField(this, box, "ガソリン単価 (円/L)",
                edit != null && edit.liters > 0 ? trim(edit.cost / edit.liters, 1) : "");
        EditText cost = Ui.numField(this, box, "金額 (円)", edit != null ? num(edit.cost) : "");
        TextView calcNote = Ui.label(this, box, "給油量・単価・金額のうち2つを入力すると、残りを自動で計算します。");
        calcNote.setTextSize(12);
        bindFuelCalc(liters, price, cost);
        CheckBox full = new CheckBox(this);
        full.setText("満タン給油");
        full.setChecked(edit == null || edit.full);
        box.addView(full);

        showDialog(edit == null ? "給油を記録" : "給油を編集", box,
                edit == null ? null : () -> store.remove(edit),
                () -> {
                    double o = Double.parseDouble(odo.getText().toString());
                    double l = Double.parseDouble(liters.getText().toString());
                    double m = Double.parseDouble(cost.getText().toString());
                    if (l <= 0) throw new NumberFormatException();
                    Fill f = edit != null ? edit : new Fill();
                    f.date = date[0];
                    f.odo = o;
                    f.liters = l;
                    f.cost = m;
                    f.full = full.isChecked();
                    if (edit == null) store.add(f);
                });
    }

    private void editExpense(final Expense edit) {
        LinearLayout box = dialogBox();
        String[] date = datePicker(box, edit != null ? edit.date : null);
        Spinner cat = Ui.stringSpinner(this, box, "種別", java.util.Arrays.asList(Expense.CATEGORIES),
                edit != null ? edit.category : Expense.CATEGORIES[0]);
        EditText cost = Ui.numField(this, box, "金額 (円)", edit != null ? num(edit.cost) : "");
        EditText memo = Ui.field(this, box, "メモ(例: 自動車税、ワイパーブレード)",
                edit != null ? edit.memo : "", InputType.TYPE_CLASS_TEXT);

        showDialog(edit == null ? "費用を記録" : "費用を編集", box,
                edit == null ? null : () -> store.remove(edit),
                () -> {
                    double c = Double.parseDouble(cost.getText().toString().trim());
                    Expense e = edit != null ? edit : new Expense();
                    e.date = date[0];
                    e.category = (String) cat.getSelectedItem();
                    e.cost = c;
                    e.memo = memo.getText().toString();
                    if (edit == null) store.add(e);
                });
    }

    private void editService(final Service edit) {
        LinearLayout box = dialogBox();
        String[] date = datePicker(box, edit != null ? edit.date : null);

        // Items come from settings; a record's own item stays selectable even if removed there.
        List<String> names = store.typeNames();
        Spinner type = Ui.stringSpinner(this, box, "項目", names,
                edit != null ? edit.type : names.get(0));
        final List<String> options = new ArrayList<>(names);
        if (edit != null && !options.contains(edit.type)) options.add(edit.type);
        int sel = type.getSelectedItemPosition();
        ServiceType def = store.type(options.get(sel));

        EditText odo = Ui.numField(this, box, "総走行距離 (km)", edit != null ? num(edit.odo) : defaultOdo());
        EditText cost = Ui.numField(this, box, "金額 (円)", edit != null ? num(edit.cost) : "");
        EditText memo = Ui.field(this, box, "メモ(「その他」は項目名として使用)",
                edit != null ? edit.memo : "", InputType.TYPE_CLASS_TEXT);
        Ui.Choice intKm = Ui.choice(this, box, "次回まで(距離)", Ui.KM_CHOICES,
                edit != null ? edit.intervalKm : (def != null ? def.km : 0), "km後");
        Ui.Choice intMo = Ui.choice(this, box, "次回まで(期間)", Ui.MONTH_CHOICES,
                edit != null ? edit.intervalMonths : (def != null ? def.months : 0), "ヶ月後");

        // Changing the item selects that item's standard intervals
        // (ignore the initial callback Spinner fires on first layout).
        final int[] lastSel = { sel };
        type.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int i, long id) {
                if (i == lastSel[0]) return;
                lastSel[0] = i;
                ServiceType t = store.type(options.get(i));
                intKm.select(t != null ? t.km : 0);
                intMo.select(t != null ? t.months : 0);
            }
            public void onNothingSelected(AdapterView<?> p) { }
        });

        showDialog(edit == null ? "整備を記録" : "整備を編集", box,
                edit == null ? null : () -> store.remove(edit),
                () -> {
                    double o = Double.parseDouble(odo.getText().toString());
                    String c = cost.getText().toString().trim();
                    Service s = edit != null ? edit : new Service();
                    s.date = date[0];
                    s.type = (String) type.getSelectedItem();
                    s.odo = o;
                    s.cost = c.isEmpty() ? 0 : Double.parseDouble(c);
                    s.memo = memo.getText().toString();
                    s.intervalKm = intKm.value();
                    s.intervalMonths = intMo.value();
                    if (edit == null) store.add(s);
                });
    }

    private int dp(int v) { return Ui.dp(this, v); }
}
