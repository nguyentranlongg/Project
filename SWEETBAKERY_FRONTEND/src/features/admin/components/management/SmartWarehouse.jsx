import { useCallback, useEffect, useState } from "react";
import { TrendingUp, TrendingDown, AlertTriangle, ClipboardList, Sparkles, Download, X, RefreshCw, Target, Tag } from "lucide-react";
import adminApi from "../../apis/adminApi";

const money = (v) => `${Math.round(v || 0).toLocaleString("vi-VN")}đ`;
const fmtTime = (v) => (v ? new Date(v).toLocaleString("vi-VN", { dateStyle: "short", timeStyle: "short" }) : "");
const isoDate = (d) => {
  const z = new Date(d.getTime() - d.getTimezoneOffset() * 60000);
  return z.toISOString().slice(0, 10);
};
const errMsg = (err, fallback) => err?.response?.data?.message || fallback;

/** Xuất bảng ra file CSV (Excel mở được, giữ tiếng Việt nhờ BOM). */
function exportCsv(filename, header, rows) {
  const esc = (v) => `"${String(v ?? "").replace(/"/g, '""')}"`;
  const csv = [header, ...rows].map((r) => r.map(esc).join(",")).join("\r\n");
  const blob = new Blob(["﻿" + csv], { type: "text/csv;charset=utf-8" });
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  a.download = filename;
  a.click();
  URL.revokeObjectURL(a.href);
}

const TABS = [
  { id: "forecast", label: "Dự báo & đề xuất sản xuất", icon: Sparkles },
  { id: "expiry", label: "Lô cận hạn", icon: AlertTriangle },
  { id: "report", label: "Xuất – Nhập – Tồn", icon: ClipboardList },
];

export default function SmartWarehouse() {
  const [tab, setTab] = useState("forecast");
  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-slate-800">Kho thông minh</h1>
        <p className="text-slate-500 text-sm">
          Dự báo nhu cầu, đề xuất sản xuất, cảnh báo cận hạn và báo cáo xuất – nhập – tồn.
        </p>
      </div>
      <div className="flex flex-wrap gap-2 border-b border-slate-200">
        {TABS.map(({ id, label, icon: Icon }) => (
          <button
            key={id}
            onClick={() => setTab(id)}
            className={`flex items-center gap-2 px-4 py-2 -mb-px border-b-2 text-sm font-medium ${
              tab === id ? "border-amber-600 text-amber-700" : "border-transparent text-slate-500 hover:text-slate-700"
            }`}
          >
            <Icon size={16} /> {label}
          </button>
        ))}
      </div>
      {tab === "forecast" && <ForecastTab />}
      {tab === "expiry" && <NearExpiryTab />}
      {tab === "report" && <StockReportTab />}
    </div>
  );
}

function Stat({ label, value, tone = "slate" }) {
  const tones = {
    slate: "bg-white text-slate-800",
    amber: "bg-amber-50 text-amber-800",
    red: "bg-red-50 text-red-700",
    green: "bg-emerald-50 text-emerald-700",
  };
  return (
    <div className={`rounded-xl border border-slate-200 p-4 ${tones[tone]}`}>
      <div className="text-xs text-slate-500">{label}</div>
      <div className="text-xl font-bold mt-1">{value}</div>
    </div>
  );
}

/* ======================== 1. DỰ BÁO ======================== */

const LEVEL = {
  PRODUCE: { label: "Cần sản xuất", cls: "bg-amber-100 text-amber-800" },
  OK: { label: "Đủ hàng", cls: "bg-emerald-100 text-emerald-700" },
  OVERSTOCK: { label: "Dư hàng", cls: "bg-red-100 text-red-700" },
  NO_DATA: { label: "Chưa có dữ liệu", cls: "bg-slate-100 text-slate-500" },
};

function ForecastTab() {
  const [days, setDays] = useState(14);
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [filter, setFilter] = useState("ALL");
  const [busy, setBusy] = useState("");

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await adminApi.getDemandForecast(days);
      setData(res.data?.data);
    } catch (err) {
      alert(errMsg(err, "Không tải được dự báo."));
    } finally {
      setLoading(false);
    }
  }, [days]);

  useEffect(() => {
    load();
  }, [load]);

  const request = async (item) => {
    if (!window.confirm(`Gửi yêu cầu bếp làm thêm ${item.suggestedQuantity} "${item.pastryName}"?`)) return;
    setBusy(item.pastryId);
    try {
      const res = await adminApi.requestProductionQty(item.pastryId, item.suggestedQuantity);
      alert(res.data?.message || "Đã gửi yêu cầu.");
      await load();
    } catch (err) {
      alert(errMsg(err, "Gửi yêu cầu thất bại."));
    } finally {
      setBusy("");
    }
  };

  const items = (data?.items || []).filter((i) => filter === "ALL" || i.level === filter);

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div className="text-sm text-slate-600">
          {data && (
            <>
              Dự báo cho <b>{data.forecastWeekday}, {new Date(data.forecastDate).toLocaleDateString("vi-VN")}</b>
              <div className="text-xs text-slate-400">Phương pháp: {data.method}. Đề xuất = ⌈dự báo × số ngày phủ × 1,2⌉ − tồn còn hạn.</div>
            </>
          )}
        </div>
        <div className="flex items-center gap-2 text-sm">
          <label>Dữ liệu</label>
          <select value={days} onChange={(e) => setDays(Number(e.target.value))} className="border rounded-lg px-2 py-1.5">
            <option value={7}>7 ngày</option>
            <option value={14}>14 ngày</option>
            <option value={30}>30 ngày</option>
          </select>
          <select value={filter} onChange={(e) => setFilter(e.target.value)} className="border rounded-lg px-2 py-1.5">
            <option value="ALL">Tất cả</option>
            <option value="PRODUCE">Cần sản xuất</option>
            <option value="OVERSTOCK">Dư hàng</option>
            <option value="OK">Đủ hàng</option>
          </select>
          <button onClick={load} className="p-2 border rounded-lg hover:bg-slate-50" title="Tải lại">
            <RefreshCw size={16} />
          </button>
        </div>
      </div>

      {data && (
        <div className="grid grid-cols-2 md:grid-cols-3 gap-3">
          <Stat label="Sản phẩm cần sản xuất" value={data.needProductionCount} tone="amber" />
          <Stat label="Tổng số lượng đề xuất" value={`${data.totalSuggested} cái`} tone="green" />
          <Stat label="Sản phẩm dư hàng" value={data.overstockCount} tone="red" />
        </div>
      )}

      <AccuracyPanel windowDays={days} />

      <div className="bg-white rounded-xl border border-slate-200 overflow-x-auto">
        <table className="w-full text-sm">
          <thead className="bg-slate-50 text-slate-600">
            <tr>
              <th className="text-left p-3">Bánh</th>
              <th className="text-right p-3" title="Tổng số bán trong 7 ngày gần nhất (không tính hôm nay), không phụ thuộc ô Dữ liệu">
                Đã bán 7 ngày qua
              </th>
              <th className="text-right p-3" title="(7 ngày gần nhất − 7 ngày liền trước) ÷ 7 ngày liền trước">
                So với 7 ngày trước
              </th>
              <th className="text-right p-3" title="Trung bình mỗi ngày trong số ngày chọn ở ô Dữ liệu">
                TB/ngày ({days} ngày)
              </th>
              <th className="text-right p-3">Dự báo mai</th>
              <th className="text-right p-3">Tồn còn hạn</th>
              <th className="text-right p-3">Đề xuất làm</th>
              <th className="text-left p-3">Đánh giá</th>
              <th className="p-3"></th>
            </tr>
          </thead>
          <tbody>
            {loading ? (
              <tr><td colSpan={9} className="text-center p-6 text-slate-400">Đang tính dự báo…</td></tr>
            ) : items.length === 0 ? (
              <tr><td colSpan={9} className="text-center p-6 text-slate-400">Không có sản phẩm phù hợp.</td></tr>
            ) : (
              items.map((i) => (
                <tr key={i.pastryId} className="border-t border-slate-100 align-top">
                  <td className="p-3">
                    <div className="font-medium text-slate-800">{i.pastryName}</div>
                    <div className="text-xs text-slate-400">{i.categoryName} · HSD {i.shelfLifeDays} ngày</div>
                  </td>
                  <td className="p-3 text-right">{i.soldLast7}</td>
                  <td className="p-3 text-right">
                    {i.trendPercent == null ? (
                      <span className="text-slate-400">–</span>
                    ) : (
                      <span className={`inline-flex items-center gap-1 ${i.trendPercent >= 0 ? "text-emerald-600" : "text-red-600"}`}>
                        {i.trendPercent >= 0 ? <TrendingUp size={14} /> : <TrendingDown size={14} />}
                        {i.trendPercent > 0 ? "+" : ""}{i.trendPercent}%
                      </span>
                    )}
                  </td>
                  <td className="p-3 text-right">{i.avgDaily}</td>
                  <td className="p-3 text-right font-semibold" title={`Hệ số thứ trong tuần: ×${i.weekdayFactor}`}>
                    {i.forecastTomorrow}
                  </td>
                  <td className="p-3 text-right">{i.usableStock}</td>
                  <td className="p-3 text-right font-bold text-amber-700">{i.suggestedQuantity || "–"}</td>
                  <td className="p-3 max-w-xs">
                    <span className={`px-2 py-0.5 rounded-full text-xs font-medium ${LEVEL[i.level]?.cls}`}>
                      {LEVEL[i.level]?.label}
                    </span>
                    <div className="text-xs text-slate-500 mt-1">{i.advice}</div>
                  </td>
                  <td className="p-3 text-right whitespace-nowrap">
                    {i.suggestedQuantity > 0 &&
                      (i.pendingRequest ? (
                        <span className="text-xs text-slate-400">Đã gửi bếp</span>
                      ) : (
                        <button
                          disabled={busy === i.pastryId}
                          onClick={() => request(i)}
                          className="px-3 py-1.5 rounded-lg bg-amber-600 text-white text-xs hover:bg-amber-700 disabled:opacity-50"
                        >
                          Yêu cầu sản xuất
                        </button>
                      ))}
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
    </div>
  );
}

/* ---------- Độ chính xác dự báo (backtest) ---------- */

const pct = (v) => (v == null ? "–" : `${String(v).replace(".", ",")}%`);
const num = (v) => (v == null ? "–" : String(v).replace(".", ","));

function AccuracyPanel({ windowDays }) {
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [showItems, setShowItems] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await adminApi.getForecastAccuracy(windowDays, 14);
      setData(res.data?.data);
    } catch {
      setData(null);
    } finally {
      setLoading(false);
    }
  }, [windowDays]);

  useEffect(() => {
    load();
  }, [load]);

  if (loading) {
    return <div className="rounded-xl border border-slate-200 bg-white p-4 text-sm text-slate-400">Đang đánh giá độ chính xác dự báo…</div>;
  }
  if (!data) return null;

  const better = data.improvementVsNaive != null && data.improvementVsNaive > 0;
  const rows = [
    { name: "Hệ thống (WMA × hệ số thứ)", mae: data.maeModel, wape: data.wapeModel, mape: data.mapeModel, highlight: true },
    { name: "Trung bình 7 ngày", mae: data.maeMa7, wape: data.wapeMa7, mape: data.mapeMa7 },
    { name: "Ngây thơ (bán bằng hôm qua)", mae: data.maeNaive, wape: data.wapeNaive, mape: data.mapeNaive },
  ];

  return (
    <div className="rounded-xl border border-slate-200 bg-white p-4 space-y-3">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h3 className="font-semibold text-slate-800 flex items-center gap-2">
            <Target size={16} className="text-amber-600" /> Độ chính xác dự báo (kiểm tra lại trên lịch sử bán đã có)
          </h3>
          <p className="text-xs text-slate-500 mt-1">
            {data.method}. Kỳ kiểm tra {new Date(data.fromDate).toLocaleDateString("vi-VN")} – {new Date(data.toDate).toLocaleDateString("vi-VN")},{" "}
            {data.pastryCount} sản phẩm, {data.points} điểm dự báo, {data.actualTotal} cái bán thực tế.
          </p>
        </div>
        {data.improvementVsNaive != null && (
          <div className={`rounded-lg px-3 py-2 text-center ${better ? "bg-emerald-50 text-emerald-700" : "bg-red-50 text-red-700"}`}>
            <div className="text-2xl font-bold">{better ? "−" : "+"}{pct(Math.abs(data.improvementVsNaive))}</div>
            <div className="text-xs">sai số so với dự báo ngây thơ</div>
          </div>
        )}
      </div>

      <table className="w-full text-sm">
        <thead className="text-slate-500">
          <tr>
            <th className="text-left py-1">Phương pháp</th>
            <th className="text-right py-1" title="Sai trung bình mỗi ngày, mỗi sản phẩm">MAE (cái)</th>
            <th className="text-right py-1" title="Tổng sai / tổng bán thực tế">WAPE</th>
            <th className="text-right py-1" title="Sai % trung bình trên các ngày có bán">MAPE</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.name} className={`border-t border-slate-100 ${r.highlight ? "font-semibold text-amber-800" : "text-slate-600"}`}>
              <td className="py-1.5">{r.name}</td>
              <td className="py-1.5 text-right">{num(r.mae)}</td>
              <td className="py-1.5 text-right">{pct(r.wape)}</td>
              <td className="py-1.5 text-right">{pct(r.mape)}</td>
            </tr>
          ))}
        </tbody>
      </table>

      <p className="text-sm text-slate-700">{data.conclusion}</p>

      {data.items?.length > 0 && (
        <div>
          <button onClick={() => setShowItems((v) => !v)} className="text-xs text-amber-700 hover:underline">
            {showItems ? "Ẩn chi tiết từng sản phẩm" : "Xem chi tiết từng sản phẩm"}
          </button>
          {showItems && (
            <table className="w-full text-xs mt-2">
              <thead className="text-slate-500">
                <tr>
                  <th className="text-left py-1">Bánh</th>
                  <th className="text-right py-1">Bán thực tế</th>
                  <th className="text-right py-1">MAE hệ thống</th>
                  <th className="text-right py-1">MAE ngây thơ</th>
                  <th className="text-right py-1">WAPE hệ thống</th>
                </tr>
              </thead>
              <tbody>
                {data.items.map((i) => (
                  <tr key={i.pastryId} className="border-t border-slate-100">
                    <td className="py-1">{i.pastryName}</td>
                    <td className="py-1 text-right">{i.actualTotal}</td>
                    <td className={`py-1 text-right ${i.maeModel <= i.maeNaive ? "text-emerald-700" : "text-red-600"}`}>{num(i.maeModel)}</td>
                    <td className="py-1 text-right">{num(i.maeNaive)}</td>
                    <td className="py-1 text-right">{pct(i.wapeModel)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}
    </div>
  );
}

/* ======================== 2. CẬN HẠN ======================== */

const SEVERITY = {
  HIGH: { label: "Rủi ro cao", cls: "bg-red-100 text-red-700" },
  MEDIUM: { label: "Rủi ro vừa", cls: "bg-amber-100 text-amber-800" },
  LOW: { label: "Bán kịp", cls: "bg-emerald-100 text-emerald-700" },
};

function NearExpiryTab() {
  const [hours, setHours] = useState(24);
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState("");

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await adminApi.getNearExpiry(hours);
      setData(res.data?.data);
    } catch (err) {
      alert(errMsg(err, "Không tải được danh sách cận hạn."));
    } finally {
      setLoading(false);
    }
  }, [hours]);

  useEffect(() => {
    load();
  }, [load]);

  const dispose = async (b) => {
    const reason = window.prompt(
      `Hủy toàn bộ ${b.quantityRemaining} "${b.pastryName}" của lô hết hạn ${fmtTime(b.expiryDate)}?\nNhập lý do (có thể để trống):`,
      "Cận hạn, không bán kịp"
    );
    if (reason === null) return;
    setBusy(b.batchId);
    try {
      const res = await adminApi.disposeBatch(b.batchId, reason);
      alert(res.data?.message || "Đã hủy lô.");
      await load();
    } catch (err) {
      alert(errMsg(err, "Hủy lô thất bại."));
    } finally {
      setBusy("");
    }
  };

  const applyDiscount = async (b) => {
    const input = window.prompt(
      `Giảm giá "${b.pastryName}" (lô hết hạn ${fmtTime(b.expiryDate)}) bao nhiêu %?\nGiảm giá tự hết khi lô bán hết, bị hủy hoặc tới hạn.`,
      String(b.suggestedDiscount || 20)
    );
    if (input === null) return;
    const percent = Number(input);
    if (!Number.isFinite(percent) || percent < 5 || percent > 90) {
      alert("Mức giảm phải từ 5% đến 90%.");
      return;
    }
    setBusy(b.batchId);
    try {
      const res = await adminApi.applyBatchDiscount(b.batchId, percent);
      alert(res.data?.message || "Đã áp giảm giá.");
      await load();
    } catch (err) {
      alert(errMsg(err, "Áp giảm giá thất bại."));
    } finally {
      setBusy("");
    }
  };

  const removeDiscount = async (b) => {
    if (!window.confirm(`Bỏ giảm giá, đưa "${b.pastryName}" về giá gốc?`)) return;
    setBusy(b.batchId);
    try {
      await adminApi.removePastryDiscount(b.pastryId);
      await load();
    } catch (err) {
      alert(errMsg(err, "Bỏ giảm giá thất bại."));
    } finally {
      setBusy("");
    }
  };

  const applyAll = async () => {
    if (!window.confirm(`Tự áp mức giảm đề xuất cho mọi lô có nguy cơ dư trong ${hours} giờ tới?`)) return;
    setBusy("ALL");
    try {
      const res = await adminApi.applySuggestedDiscounts(hours);
      alert(res.data?.message || "Đã áp giảm giá.");
      await load();
    } catch (err) {
      alert(errMsg(err, "Áp giảm giá thất bại."));
    } finally {
      setBusy("");
    }
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="text-sm text-slate-600">
          Ước tính phần không bán kịp của từng lô theo nguyên tắc <b>FEFO</b> (lô hết hạn trước bán trước) và lượng bán dự báo.
        </p>
        <div className="flex items-center gap-2 text-sm">
          <label>Hết hạn trong</label>
          <select value={hours} onChange={(e) => setHours(Number(e.target.value))} className="border rounded-lg px-2 py-1.5">
            <option value={12}>12 giờ</option>
            <option value={24}>24 giờ</option>
            <option value={48}>48 giờ</option>
            <option value={72}>72 giờ</option>
          </select>
          <button onClick={load} className="p-2 border rounded-lg hover:bg-slate-50" title="Tải lại">
            <RefreshCw size={16} />
          </button>
          <button
            onClick={applyAll}
            disabled={busy === "ALL" || !data?.items?.some((b) => b.suggestedDiscount > 0)}
            className="flex items-center gap-1 px-3 py-1.5 rounded-lg bg-amber-600 text-white hover:bg-amber-700 disabled:opacity-50"
          >
            <Tag size={14} /> Tự áp giảm giá đề xuất
          </button>
        </div>
      </div>

      {data && (
        <div className="grid grid-cols-2 md:grid-cols-4 gap-3">
          <Stat label="Số lô cận hạn" value={data.batchCount} />
          <Stat label="Số lượng cận hạn" value={`${data.totalQuantity} cái`} tone="amber" />
          <Stat label="Dự kiến không bán kịp" value={`${data.totalUnsold} cái`} tone="red" />
          <Stat label="Giá vốn có nguy cơ mất" value={money(data.totalCostAtRisk)} tone="red" />
        </div>
      )}

      <div className="bg-white rounded-xl border border-slate-200 overflow-x-auto">
        <table className="w-full text-sm">
          <thead className="bg-slate-50 text-slate-600">
            <tr>
              <th className="text-left p-3">Bánh</th>
              <th className="text-left p-3">Hạn sử dụng</th>
              <th className="text-right p-3">Còn lại</th>
              <th className="text-right p-3">Dự kiến bán</th>
              <th className="text-right p-3">Không bán kịp</th>
              <th className="text-left p-3">Đề xuất xử lý</th>
              <th className="p-3"></th>
            </tr>
          </thead>
          <tbody>
            {loading ? (
              <tr><td colSpan={7} className="text-center p-6 text-slate-400">Đang phân tích…</td></tr>
            ) : !data?.items?.length ? (
              <tr><td colSpan={7} className="text-center p-6 text-slate-400">Không có lô nào sắp hết hạn trong {hours} giờ tới. 🎉</td></tr>
            ) : (
              data.items.map((b) => (
                <tr key={b.batchId} className="border-t border-slate-100 align-top">
                  <td className="p-3 font-medium text-slate-800">{b.pastryName}</td>
                  <td className="p-3">
                    {fmtTime(b.expiryDate)}
                    <div className="text-xs text-slate-400">còn {b.hoursLeft} giờ</div>
                  </td>
                  <td className="p-3 text-right">{b.quantityRemaining}</td>
                  <td className="p-3 text-right">{b.expectedSales}</td>
                  <td className="p-3 text-right font-bold text-red-600">
                    {b.estimatedUnsold}
                    {b.estimatedUnsold > 0 && <div className="text-xs font-normal text-slate-400">{money(b.costAtRisk)} vốn</div>}
                  </td>
                  <td className="p-3 max-w-sm">
                    <span className={`px-2 py-0.5 rounded-full text-xs font-medium ${SEVERITY[b.severity]?.cls}`}>
                      {SEVERITY[b.severity]?.label}
                    </span>
                    <div className="text-xs text-slate-500 mt-1">{b.suggestion}</div>
                    {b.activeDiscount != null && (
                      <div className="mt-1 text-xs font-medium text-emerald-700">
                        {b.discountOnThisBatch ? `Đang giảm ${b.activeDiscount}% cho lô này` : `Bánh đang giảm ${b.activeDiscount}% (lô khác)`}
                      </div>
                    )}
                  </td>
                  <td className="p-3 text-right space-y-1 whitespace-nowrap">
                    {b.discountOnThisBatch ? (
                      <button
                        disabled={busy === b.batchId}
                        onClick={() => removeDiscount(b)}
                        className="block w-full px-3 py-1.5 rounded-lg border border-slate-300 text-slate-600 text-xs hover:bg-slate-50 disabled:opacity-50"
                      >
                        Bỏ giảm giá
                      </button>
                    ) : (
                      b.suggestedDiscount > 0 && (
                        <button
                          disabled={busy === b.batchId}
                          onClick={() => applyDiscount(b)}
                          className="block w-full px-3 py-1.5 rounded-lg bg-amber-600 text-white text-xs hover:bg-amber-700 disabled:opacity-50"
                        >
                          Giảm {b.suggestedDiscount}%
                        </button>
                      )
                    )}
                    <button
                      disabled={busy === b.batchId}
                      onClick={() => dispose(b)}
                      className="block w-full px-3 py-1.5 rounded-lg border border-red-300 text-red-600 text-xs hover:bg-red-50 disabled:opacity-50"
                    >
                      Hủy lô
                    </button>
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
    </div>
  );
}

/* ======================== 3. XUẤT – NHẬP – TỒN ======================== */

function StockReportTab() {
  const today = new Date();
  const [from, setFrom] = useState(isoDate(new Date(today.getFullYear(), today.getMonth(), 1)));
  const [to, setTo] = useState(isoDate(today));
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(false);
  const [card, setCard] = useState(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await adminApi.getStockReport(from, to);
      setData(res.data?.data);
    } catch (err) {
      alert(errMsg(err, "Không tải được báo cáo."));
    } finally {
      setLoading(false);
    }
  }, [from, to]);

  useEffect(() => {
    load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const openCard = async (row) => {
    try {
      const res = await adminApi.getStockCard(row.pastryId, from, to);
      setCard(res.data?.data);
    } catch (err) {
      alert(errMsg(err, "Không tải được thẻ kho."));
    }
  };

  const exportReport = () => {
    if (!data) return;
    exportCsv(
      `xuat-nhap-ton_${from}_${to}.csv`,
      ["Bánh", "Danh mục", "Tồn đầu", "Nhập", "Xuất bán", "Hủy", "Điều chỉnh", "Tồn cuối", "Giá vốn", "Giá trị hủy", "Giá trị tồn"],
      data.rows.map((r) => [
        r.pastryName, r.categoryName, r.opening, r.received, r.sold, r.disposed, r.adjusted, r.closing,
        r.costPrice, Math.round(r.disposedValue), Math.round(r.closingValue),
      ])
    );
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end gap-3 text-sm">
        <div>
          <label className="block text-xs text-slate-500">Từ ngày</label>
          <input type="date" value={from} onChange={(e) => setFrom(e.target.value)} className="border rounded-lg px-2 py-1.5" />
        </div>
        <div>
          <label className="block text-xs text-slate-500">Đến ngày</label>
          <input type="date" value={to} onChange={(e) => setTo(e.target.value)} className="border rounded-lg px-2 py-1.5" />
        </div>
        <button onClick={load} className="px-4 py-2 rounded-lg bg-amber-600 text-white hover:bg-amber-700">Xem báo cáo</button>
        <button onClick={exportReport} disabled={!data} className="flex items-center gap-1 px-4 py-2 rounded-lg border hover:bg-slate-50 disabled:opacity-50">
          <Download size={16} /> Xuất Excel
        </button>
      </div>

      {data && (
        <div className="grid grid-cols-2 md:grid-cols-6 gap-3">
          <Stat label="Tồn đầu kỳ" value={data.opening} />
          <Stat label="Nhập trong kỳ" value={`+${data.received}`} tone="green" />
          <Stat label="Xuất bán" value={`−${data.sold}`} tone="amber" />
          <Stat label="Hủy (hao hụt)" value={`−${data.disposed}`} tone="red" />
          <Stat label="Tồn cuối kỳ" value={data.closing} />
          <Stat label="Giá trị hao hụt" value={money(data.disposedValue)} tone="red" />
        </div>
      )}

      <div className="bg-white rounded-xl border border-slate-200 overflow-x-auto">
        <table className="w-full text-sm">
          <thead className="bg-slate-50 text-slate-600">
            <tr>
              <th className="text-left p-3">Bánh</th>
              <th className="text-right p-3">Tồn đầu</th>
              <th className="text-right p-3">Nhập</th>
              <th className="text-right p-3">Xuất bán</th>
              <th className="text-right p-3">Hủy</th>
              <th className="text-right p-3">Điều chỉnh</th>
              <th className="text-right p-3">Tồn cuối</th>
              <th className="text-right p-3">Giá trị tồn</th>
              <th className="p-3"></th>
            </tr>
          </thead>
          <tbody>
            {loading ? (
              <tr><td colSpan={9} className="text-center p-6 text-slate-400">Đang tổng hợp…</td></tr>
            ) : !data?.rows?.length ? (
              <tr><td colSpan={9} className="text-center p-6 text-slate-400">Không có biến động trong kỳ.</td></tr>
            ) : (
              data.rows.map((r) => (
                <tr key={r.pastryId} className="border-t border-slate-100">
                  <td className="p-3">
                    <div className="font-medium text-slate-800">{r.pastryName}</div>
                    <div className="text-xs text-slate-400">{r.categoryName}</div>
                  </td>
                  <td className="p-3 text-right">{r.opening}</td>
                  <td className="p-3 text-right text-emerald-600">{r.received ? `+${r.received}` : 0}</td>
                  <td className="p-3 text-right text-amber-700">{r.sold ? `−${r.sold}` : 0}</td>
                  <td className="p-3 text-right text-red-600">{r.disposed ? `−${r.disposed}` : 0}</td>
                  <td className="p-3 text-right">{r.adjusted > 0 ? `+${r.adjusted}` : r.adjusted}</td>
                  <td className="p-3 text-right font-semibold">{r.closing}</td>
                  <td className="p-3 text-right">{money(r.closingValue)}</td>
                  <td className="p-3 text-right">
                    <button onClick={() => openCard(r)} className="text-amber-700 text-xs hover:underline whitespace-nowrap">
                      Thẻ kho
                    </button>
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>

      {card && <StockCardModal card={card} onClose={() => setCard(null)} />}
    </div>
  );
}

function StockCardModal({ card, onClose }) {
  const exportCard = () =>
    exportCsv(
      `the-kho_${card.pastryName}_${card.from}_${card.to}.csv`,
      ["Thời gian", "Loại", "Chứng từ", "Diễn giải", "Nhập", "Xuất", "Tồn"],
      [
        ["", "Tồn đầu kỳ", "", "", "", "", card.opening],
        ...card.lines.map((l) => [fmtTime(l.time), l.type, l.reference, l.note, l.quantityIn || "", l.quantityOut || "", l.balance]),
      ]
    );

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4">
      <div className="absolute inset-0 bg-black/40" onClick={onClose} />
      <div className="relative w-full max-w-4xl max-h-[85vh] flex flex-col bg-white rounded-xl shadow-xl">
        <div className="flex items-center justify-between p-5 border-b">
          <div>
            <h2 className="font-bold text-lg">Thẻ kho: {card.pastryName}</h2>
            <p className="text-xs text-slate-500">
              {new Date(card.from).toLocaleDateString("vi-VN")} – {new Date(card.to).toLocaleDateString("vi-VN")} · Tồn đầu{" "}
              <b>{card.opening}</b> · Nhập <b className="text-emerald-600">+{card.totalIn}</b> · Xuất{" "}
              <b className="text-red-600">−{card.totalOut}</b> · Tồn cuối <b>{card.closing}</b>
            </p>
          </div>
          <div className="flex items-center gap-2">
            <button onClick={exportCard} className="flex items-center gap-1 px-3 py-1.5 rounded-lg border text-sm hover:bg-slate-50">
              <Download size={14} /> Excel
            </button>
            <button onClick={onClose} className="p-1.5 rounded-lg hover:bg-slate-100"><X size={18} /></button>
          </div>
        </div>
        <div className="overflow-auto">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-slate-600 sticky top-0">
              <tr>
                <th className="text-left p-3">Thời gian</th>
                <th className="text-left p-3">Loại</th>
                <th className="text-left p-3">Chứng từ</th>
                <th className="text-left p-3">Diễn giải</th>
                <th className="text-right p-3">Nhập</th>
                <th className="text-right p-3">Xuất</th>
                <th className="text-right p-3">Tồn</th>
              </tr>
            </thead>
            <tbody>
              <tr className="bg-slate-50/60">
                <td className="p-3" colSpan={6}><i>Tồn đầu kỳ</i></td>
                <td className="p-3 text-right font-semibold">{card.opening}</td>
              </tr>
              {card.lines.length === 0 ? (
                <tr><td colSpan={7} className="text-center p-6 text-slate-400">Không có biến động trong kỳ.</td></tr>
              ) : (
                card.lines.map((l, idx) => (
                  <tr key={idx} className="border-t border-slate-100">
                    <td className="p-3 whitespace-nowrap">{fmtTime(l.time)}</td>
                    <td className="p-3">{l.type}</td>
                    <td className="p-3">{l.reference}</td>
                    <td className="p-3 text-slate-500">{l.note}</td>
                    <td className="p-3 text-right text-emerald-600">{l.quantityIn || ""}</td>
                    <td className="p-3 text-right text-red-600">{l.quantityOut || ""}</td>
                    <td className="p-3 text-right font-semibold">{l.balance}</td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
