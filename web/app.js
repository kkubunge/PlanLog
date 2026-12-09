(() => {
  const STORAGE_KEY = "planlog_web_settings_v1";
  const CACHE_KEY = "planlog_web_trips_v1";
  const BOOKMARKS_CACHE_KEY = "planlog_web_bookmarks_v1";
  const SYNC_META_KEY = "planlog_web_sync_meta_v1";
  const THEME_KEY = "planlog_web_theme_v1";
  const AUTOSYNC_KEY = "planlog_web_autosync_v1";
  const PANE_WIDTHS_KEY = "planlog_web_pane_widths_v1";
  const DEFAULT_SIDEBAR_WIDTH = 280;
  const DEFAULT_MAP_WIDTH = 380;
  const MIN_SIDEBAR_WIDTH = 160;
  const MIN_CENTER_WIDTH = 320;
  const MIN_MAP_WIDTH = 220;
  const RESIZER_SIZE = 6;
  const DEFAULT_REPO = "kkubunge/PlanLog-Data";
  const DEFAULT_BRANCH = "main";
  const WEB_BASE_URL = "https://kkubunge.github.io/PlanLog/";

  const COVER_COLORS = ["#1D6FA5", "#E76F51", "#2A9D8F", "#5E60CE", "#D97706"];
  const DAY_COLORS = ["#E76F51", "#1D6FA5", "#2A9D8F", "#E9963A", "#7B5EA7", "#D64576"];
  const CATEGORY_LABELS = {
    SIGHTSEEING: "관광지",
    FOOD: "맛집",
    CAFE: "카페",
    HOTEL: "숙소",
    SHOPPING: "쇼핑",
    TRANSPORT: "교통/이동",
    ACTIVITY: "액티비티",
    ETC: "기타",
  };

  let quotaWarned = false;
  function safeStorageSet(key, value) {
    try {
      localStorage.setItem(key, value);
      return true;
    } catch (err) {
      if (!quotaWarned) {
        quotaWarned = true;
        console.warn("localStorage quota exceeded:", err);
        setTimeout(() => toast("브라우저 로컬 캐시 용량이 가득 찼습니다. 사진이 많은 경우 일부 캐시만 생략되며 원격 동기화는 계속됩니다."), 100);
      }
      return false;
    }
  }

  function loadSyncMeta() {
    const fallback = {
      remoteShas: {},
      pendingUploadIds: [],
      pendingDeleteIds: [],
      bookmarksRemoteSha: "",
      bookmarksPendingUpload: false,
      pendingDeleteBookmarkIds: [],
      pendingUpsertBookmarkIds: [],
      bookmarksKnownRemoteIds: [],
    };
    try {
      const parsed = JSON.parse(localStorage.getItem(SYNC_META_KEY) || "{}") || {};
      return {
        remoteShas: parsed.remoteShas && typeof parsed.remoteShas === "object" ? parsed.remoteShas : {},
        pendingUploadIds: Array.isArray(parsed.pendingUploadIds) ? parsed.pendingUploadIds : [],
        pendingDeleteIds: Array.isArray(parsed.pendingDeleteIds) ? parsed.pendingDeleteIds : [],
        bookmarksRemoteSha: typeof parsed.bookmarksRemoteSha === "string" ? parsed.bookmarksRemoteSha : "",
        bookmarksPendingUpload: Boolean(parsed.bookmarksPendingUpload),
        pendingDeleteBookmarkIds: Array.isArray(parsed.pendingDeleteBookmarkIds) ? parsed.pendingDeleteBookmarkIds : [],
        pendingUpsertBookmarkIds: Array.isArray(parsed.pendingUpsertBookmarkIds) ? parsed.pendingUpsertBookmarkIds : [],
        bookmarksKnownRemoteIds: Array.isArray(parsed.bookmarksKnownRemoteIds) ? parsed.bookmarksKnownRemoteIds : [],
      };
    } catch (_) {
      return fallback;
    }
  }

  function persistSyncMeta() {
    safeStorageSet(SYNC_META_KEY, JSON.stringify(syncMeta));
  }

  let settings = loadSettings();
  let trips = loadCachedTrips();
  let bookmarks = loadCachedBookmarks();
  let syncMeta = loadSyncMeta();
  let selectedTripId = trips[0]?.id || null;
  let selectedDay = 1; // 0 = 전체
  let activeView = "timeline";
  let editingTripId = null;
  let editingSpotId = null;
  let editingBookmarkId = null;
  let editingSpotMemoImages = [];
  let bookmarkPickMode = false;
  let selectedBmGroup = "__ALL__";
  let selectedBmCategory = "ALL";
  let isPickingSpotLocation = false;
  let isPrintingWithMaps = false;
  let isSyncing = false;
  let mapInstance = null;
  let mapLayerGroup = null;

  const $ = (id) => document.getElementById(id);

  function hasCoords(obj) {
    return Number.isFinite(obj?.latitude) && Number.isFinite(obj?.longitude) && !(obj.latitude === 0 && obj.longitude === 0);
  }

  function dayColor(day) {
    return DAY_COLORS[(Math.max(1, day) - 1) % DAY_COLORS.length];
  }

  function uuid() {
    if (crypto && crypto.randomUUID) return crypto.randomUUID();
    return "id_" + Date.now() + "_" + Math.random().toString(16).slice(2, 8);
  }

  // UTF-8 안전 Base64 / Base64URL
  function bytesToBase64(bytes) {
    let bin = "";
    for (let i = 0; i < bytes.length; i += 0x8000) {
      bin += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
    }
    return btoa(bin);
  }
  function textToBase64(text) {
    return bytesToBase64(new TextEncoder().encode(text));
  }
  function base64ToText(b64) {
    const clean = b64.replace(/\s+/g, "");
    const bin = atob(clean);
    const bytes = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    return new TextDecoder("utf-8").decode(bytes);
  }
  function toBase64Url(text) {
    return textToBase64(text).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  }

  function decodeSetupCode(rawInput) {
    const trimmed = String(rawInput || "").trim();
    if (!trimmed) return null;
    let candidate = trimmed;
    if (/^planlog:\/\//i.test(trimmed)) {
      const qIdx = trimmed.indexOf("?");
      if (qIdx < 0) return null;
      const p = new URLSearchParams(trimmed.slice(qIdx + 1));
      candidate = p.get("data") || p.get("setup") || "";
    } else if (trimmed.includes("#")) {
      const p = new URLSearchParams(trimmed.slice(trimmed.indexOf("#") + 1));
      candidate = p.get("setup") || p.get("data") || candidate;
    } else if (/^(setup|data)=/i.test(trimmed)) {
      const p = new URLSearchParams(trimmed);
      candidate = p.get("setup") || p.get("data") || "";
    }
    if (!candidate) return null;
    try { candidate = decodeURIComponent(candidate).trim(); } catch (_) {}

    if (candidate.startsWith("{")) {
      try {
        const o = JSON.parse(candidate);
        if (o.repo && o.token) return { repo: o.repo.trim(), branch: (o.branch || DEFAULT_BRANCH).trim(), token: o.token.trim() };
      } catch (_) {}
      return null;
    }

    try {
      let norm = candidate.replace(/-/g, "+").replace(/_/g, "/");
      if (norm.length % 4) norm += "=".repeat(4 - (norm.length % 4));
      const o = JSON.parse(base64ToText(norm));
      if (o.repo && o.token) return { repo: o.repo.trim(), branch: (o.branch || DEFAULT_BRANCH).trim(), token: o.token.trim() };
    } catch (_) {}
    return null;
  }

  function loadSettings() {
    let saved = {};
    try { saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || "{}") || {}; } catch (_) {}
    const localCfg = window.PLANLOG_LOCAL_CONFIG || null;
    const hashCfg = window.location.hash ? decodeSetupCode(window.location.hash) : null;
    if (hashCfg) {
      history.replaceState(null, "", window.location.pathname + window.location.search);
    }
    const merged = {
      repo: (hashCfg?.repo || localCfg?.repo || saved.repo || DEFAULT_REPO).trim(),
      branch: (hashCfg?.branch || localCfg?.branch || saved.branch || DEFAULT_BRANCH).trim(),
      token: (hashCfg?.token || localCfg?.token || saved.token || "").trim(),
      deviceName: (localCfg?.deviceName || saved.deviceName || "내 PC").trim(),
    };
    if (hashCfg) safeStorageSet(STORAGE_KEY, JSON.stringify(merged));
    return merged;
  }

  function saveSettings(next) {
    settings = { ...settings, ...next };
    safeStorageSet(STORAGE_KEY, JSON.stringify(settings));
  }

  function loadCachedTrips() {
    try {
      const arr = JSON.parse(localStorage.getItem(CACHE_KEY) || "[]");
      return Array.isArray(arr) ? arr : [];
    } catch (_) {
      return [];
    }
  }
  function persistCachedTrips() {
    trips.sort((a, b) => (b.updatedAtMs || 0) - (a.updatedAtMs || 0));
    safeStorageSet(CACHE_KEY, JSON.stringify(trips));
  }
  function loadCachedBookmarks() {
    try {
      const arr = JSON.parse(localStorage.getItem(BOOKMARKS_CACHE_KEY) || "[]");
      return Array.isArray(arr) ? arr : [];
    } catch (_) {
      return [];
    }
  }
  function persistCachedBookmarks() {
    bookmarks.sort((a, b) => (b.createdAtMs || 0) - (a.createdAtMs || 0));
    safeStorageSet(BOOKMARKS_CACHE_KEY, JSON.stringify(bookmarks));
  }

  function normalizeSpotOrder(spots) {
    const byDay = new Map();
    for (const s of spots || []) {
      const d = Math.max(1, Number(s.dayNumber || 1));
      if (!byDay.has(d)) byDay.set(d, []);
      byDay.get(d).push({ ...s, dayNumber: d });
    }
    const result = [];
    const sortedDays = Array.from(byDay.keys()).sort((a, b) => a - b);
    for (const d of sortedDays) {
      const list = byDay.get(d);
      list.sort((a, b) => (Number(a.orderIndex ?? 0) - Number(b.orderIndex ?? 0)) || String(a.startTime || "").localeCompare(String(b.startTime || "")));
      list.forEach((s, i) => {
        s.orderIndex = i;
        result.push(s);
      });
    }
    return result;
  }

  function clampSpotsToDayCount(spots, safeDayCount) {
    const maxDay = Math.max(1, Number(safeDayCount || 1));
    const hasOverflow = (spots || []).some((s) => Number(s.dayNumber || 1) > maxDay);
    if (!hasOverflow) return spots || [];
    let nextOrder = (spots || [])
      .filter((s) => Number(s.dayNumber || 1) === maxDay)
      .reduce((m, s) => Math.max(m, Number(s.orderIndex ?? -1)), -1) + 1;
    const adjusted = (spots || []).map((s) => {
      if (Number(s.dayNumber || 1) > maxDay) {
        return { ...s, dayNumber: maxDay, orderIndex: nextOrder++ };
      }
      return s;
    });
    return normalizeSpotOrder(adjusted);
  }

  function formatHoursMinutes(minutes) {
    const m = Math.max(0, Math.round(minutes || 0));
    const h = Math.floor(m / 60);
    const rem = m % 60;
    return `${h}:${String(rem).padStart(2, "0")}`;
  }

  function estimateMoveText(meters, travelMode) {
    const dist = meters < 1000 ? `${meters}m` : (meters >= 10000 ? `${Math.round(meters / 1000)}km` : `${(meters / 1000).toFixed(1)}km`);
    const mode = ["transit", "driving", "walking"].includes(travelMode) ? travelMode : "transit";
    const mins = mode === "walking"
      ? Math.max(1, Math.round(meters / 65))
      : mode === "driving"
        ? Math.max(3, Math.round(meters / 550))
        : Math.max(4, Math.round(meters / 420));
    const modeLabel = mode === "walking" ? "도보" : mode === "driving" ? "차량" : "대중교통";
    return `${dist} · ${modeLabel} 약 ${formatHoursMinutes(mins)}`;
  }

  function toast(msg) {
    const el = $("toast");
    if (!el) return;
    el.textContent = msg;
    el.classList.remove("hidden");
    clearTimeout(el._timer);
    el._timer = setTimeout(() => el.classList.add("hidden"), 2800);
  }

  function formatWon(n) {
    return (Number(n || 0)).toLocaleString("ko-KR") + "원";
  }

  function formatDayLabel(startDate, dayNum) {
    if (!startDate) return `Day ${dayNum}`;
    const parts = startDate.split("-").map(Number);
    if (parts.length !== 3) return `Day ${dayNum}`;
    const d = new Date(parts[0], parts[1] - 1, parts[2] + (dayNum - 1));
    const wd = ["일", "월", "화", "수", "목", "금", "토"][d.getDay()];
    return `Day ${dayNum} · ${d.getMonth() + 1}/${d.getDate()}(${wd})`;
  }

  function haversineMeters(lat1, lng1, lat2, lng2) {
    const R = 6371000;
    const dLat = ((lat2 - lat1) * Math.PI) / 180;
    const dLng = ((lng2 - lng1) * Math.PI) / 180;
    const a =
      Math.sin(dLat / 2) ** 2 +
      Math.cos((lat1 * Math.PI) / 180) * Math.cos((lat2 * Math.PI) / 180) * Math.sin(dLng / 2) ** 2;
    return Math.round(R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a)));
  }

  // GitHub API
  async function ghFetch(url, options = {}) {
    const resp = await fetch(url, {
      ...options,
      headers: {
        Authorization: `Bearer ${settings.token}`,
        Accept: "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        ...(options.headers || {}),
      },
    });
    if (!resp.ok) {
      let msg = `HTTP ${resp.status}`;
      try {
        const j = await resp.json();
        if (j.message) msg = `${resp.status}: ${j.message}`;
      } catch (_) {}
      const err = new Error(msg);
      err.status = resp.status;
      throw err;
    }
    return resp.json();
  }

  async function fetchRemoteFileSha(repo, branch, path) {
    try {
      const cur = await ghFetch(`https://api.github.com/repos/${repo}/contents/${path}?ref=${encodeURIComponent(branch)}`);
      return cur?.sha || null;
    } catch (err) {
      if (err?.status === 404) return null;
      throw err;
    }
  }

  async function putContentWithRetry(repo, branch, path, base64Content, message, initialSha = null) {
    const url = `https://api.github.com/repos/${repo}/contents/${path}`;
    let sha = initialSha || (await fetchRemoteFileSha(repo, branch, path));
    const doPut = (useSha) => ghFetch(url, {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        message,
        content: base64Content,
        branch,
        ...(useSha ? { sha: useSha } : {}),
      }),
    });

    try {
      const res = await doPut(sha);
      return res?.content?.sha || sha || "";
    } catch (err) {
      const freshSha = await fetchRemoteFileSha(repo, branch, path);
      if (freshSha && freshSha !== sha) {
        const res = await doPut(freshSha);
        return res?.content?.sha || freshSha;
      }
      throw err;
    }
  }

  async function deleteContentWithRetry(repo, branch, path, message, initialSha = null) {
    const url = `https://api.github.com/repos/${repo}/contents/${path}`;
    let sha = initialSha || (await fetchRemoteFileSha(repo, branch, path));
    if (!sha) return;

    const doDelete = (useSha) => ghFetch(url, {
      method: "DELETE",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ message, sha: useSha, branch }),
    });

    try {
      await doDelete(sha);
    } catch (err) {
      if (err?.status === 404) return;
      const freshSha = await fetchRemoteFileSha(repo, branch, path);
      if (!freshSha) return;
      if (freshSha !== sha) {
        await doDelete(freshSha);
        return;
      }
      throw err;
    }
  }

  function mergeBookmarksTwoWay(localList, remoteList, meta) {
    const pendingDeleteSet = new Set(meta.pendingDeleteBookmarkIds || []);
    const pendingUpsertSet = new Set(meta.pendingUpsertBookmarkIds || []);
    const knownRemoteSet = new Set(meta.bookmarksKnownRemoteIds || []);
    const hasExplicitPending = pendingDeleteSet.size > 0 || pendingUpsertSet.size > 0;

    if (!Array.isArray(remoteList)) {
      const cleanLocal = (localList || []).filter((b) => !pendingDeleteSet.has(b.id));
      cleanLocal.sort((a, b) => (b.createdAtMs || 0) - (a.createdAtMs || 0));
      return {
        merged: cleanLocal,
        shouldUpload: cleanLocal.length > 0 || Boolean(meta.bookmarksPendingUpload) || hasExplicitPending,
      };
    }

    const remoteMap = new Map(remoteList.map((b) => [b.id, b]));
    const localMap = new Map(
      (localList || []).filter((b) => !pendingDeleteSet.has(b.id)).map((b) => [b.id, b])
    );

    // 1. 이전 동기화에 존재했으나 원격에서 삭제된 북마크는 로컬에서도 제거
    for (const knownId of knownRemoteSet) {
      if (!remoteMap.has(knownId) && !pendingUpsertSet.has(knownId)) {
        localMap.delete(knownId);
      }
    }

    // 2. 원격 항목 반영 (로컬 삭제 대기 ID는 제외, 로컬 수정 대기 ID는 로컬 우선)
    for (const [id, rItem] of remoteMap.entries()) {
      if (pendingDeleteSet.has(id)) continue;
      if (pendingUpsertSet.has(id)) continue;
      if (meta.bookmarksPendingUpload && !hasExplicitPending && localMap.has(id)) continue;
      localMap.set(id, rItem);
    }

    const merged = Array.from(localMap.values()).sort((a, b) => (b.createdAtMs || 0) - (a.createdAtMs || 0));
    const remoteDiffers = merged.length !== remoteList.length ||
      merged.some((bm) => JSON.stringify(bm) !== JSON.stringify(remoteMap.get(bm.id)));

    const shouldUpload = (hasExplicitPending || meta.bookmarksPendingUpload)
      ? (remoteDiffers || hasExplicitPending)
      : Array.from(localMap.keys()).some((id) => !remoteMap.has(id) && !knownRemoteSet.has(id));

    return { merged, shouldUpload };
  }

  async function syncNow() {
    if (isSyncing) return;
    if (!settings.token || !settings.repo) {
      $("syncStatusText").textContent = "GitHub 연결 설정이 필요합니다";
      $("emptyNotice").classList.remove("hidden");
      return;
    }
    $("emptyNotice").classList.add("hidden");
    isSyncing = true;
    $("syncStatusText").textContent = "동기화 중...";

    try {
      const repo = settings.repo.trim();
      const branch = settings.branch.trim() || "main";

      // 1. 대기 중인 여행 삭제 먼저 처리
      if (syncMeta.pendingDeleteIds.length > 0) {
        const remainingDeletes = [];
        for (const delId of [...syncMeta.pendingDeleteIds]) {
          try {
            await deleteTripFromRemote(delId);
          } catch (err) {
            remainingDeletes.push(delId);
            throw err;
          }
        }
        syncMeta.pendingDeleteIds = remainingDeletes;
        persistSyncMeta();
      }

      // 2. 원격 트리 조회
      let commitSha = null;
      try {
        const ref = await ghFetch(`https://api.github.com/repos/${repo}/git/ref/heads/${encodeURIComponent(branch)}`);
        commitSha = ref?.object?.sha || null;
      } catch (e) {
        if (e?.status !== 404 && e?.status !== 409) throw e;
      }

      const remoteTree = {};
      if (commitSha) {
        const treeRes = await ghFetch(`https://api.github.com/repos/${repo}/git/trees/${commitSha}?recursive=1`);
        for (const item of treeRes.tree || []) {
          if (item.type === "blob" && item.path.startsWith("trips/") && item.path.endsWith(".json")) {
            const tripId = item.path.slice("trips/".length, -".json".length);
            remoteTree[tripId] = item.sha;
          }
        }
      }

      const localMap = new Map(trips.map((t) => [t.id, t]));
      const pendingUploadSet = new Set(syncMeta.pendingUploadIds);
      const pendingDeleteSet = new Set(syncMeta.pendingDeleteIds);
      const nextTripsMap = new Map();

      // 3. 원격 여행 반영
      for (const [tripId, sha] of Object.entries(remoteTree)) {
        if (pendingDeleteSet.has(tripId)) continue;
        const localTrip = localMap.get(tripId);
        if (syncMeta.remoteShas[tripId] === sha && localTrip && !pendingUploadSet.has(tripId)) {
          nextTripsMap.set(tripId, localTrip);
        } else {
          const blob = await ghFetch(`https://api.github.com/repos/${repo}/git/blobs/${sha}`);
          const remoteTrip = JSON.parse(base64ToText(blob.content || ""));
          if (localTrip && (localTrip.updatedAtMs || 0) > (remoteTrip.updatedAtMs || 0)) {
            nextTripsMap.set(tripId, localTrip);
            pendingUploadSet.add(tripId);
            syncMeta.remoteShas[tripId] = sha;
          } else {
            nextTripsMap.set(tripId, remoteTrip);
            syncMeta.remoteShas[tripId] = sha;
            pendingUploadSet.delete(tripId);
          }
        }
      }

      // 4. 이전에 동기화됐지만 원격에서 삭제된 여행 정리
      for (const knownId of Object.keys(syncMeta.remoteShas)) {
        if (!remoteTree[knownId] && !pendingUploadSet.has(knownId)) {
          delete syncMeta.remoteShas[knownId];
        }
      }

      // 5. 로컬 신규/수정 여행 업로드
      for (const t of trips) {
        if (pendingDeleteSet.has(t.id)) continue;
        const isLocalOnlyNew = !remoteTree[t.id] && !syncMeta.remoteShas[t.id];
        if (isLocalOnlyNew || pendingUploadSet.has(t.id)) {
          nextTripsMap.set(t.id, t);
          await pushTripToRemote(t, remoteTree[t.id] || null);
          pendingUploadSet.delete(t.id);
        }
      }

      syncMeta.pendingUploadIds = Array.from(pendingUploadSet);
      trips = Array.from(nextTripsMap.values());
      persistCachedTrips();
      if (!trips.some((t) => t.id === selectedTripId)) {
        selectedTripId = trips[0]?.id || null;
      }

      // 6. 북마크(bookmarks.json) 양방향 동기화 (삭제 tombstone 반영)
      let remoteBmList = null;
      let remoteBmSha = "";
      try {
        const bmRes = await ghFetch(`https://api.github.com/repos/${repo}/contents/bookmarks.json?ref=${encodeURIComponent(branch)}`);
        if (bmRes?.content) {
          remoteBmSha = bmRes.sha || "";
          const parsedBm = JSON.parse(base64ToText(bmRes.content));
          if (Array.isArray(parsedBm)) {
            remoteBmList = parsedBm;
          }
        }
      } catch (err) {
        if (err?.status !== 404) throw err;
      }

      const bmMerge = mergeBookmarksTwoWay(bookmarks, remoteBmList, syncMeta);
      bookmarks = bmMerge.merged;
      persistCachedBookmarks();

      if (bmMerge.shouldUpload) {
        const newSha = await putContentWithRetry(
          repo,
          branch,
          "bookmarks.json",
          textToBase64(JSON.stringify(bookmarks, null, 2)),
          `Sync bookmarks from ${settings.deviceName}`,
          remoteBmSha || syncMeta.bookmarksRemoteSha || null,
        );
        syncMeta.bookmarksRemoteSha = newSha;
      } else if (remoteBmSha) {
        syncMeta.bookmarksRemoteSha = remoteBmSha;
      }
      syncMeta.bookmarksPendingUpload = false;
      syncMeta.pendingDeleteBookmarkIds = [];
      syncMeta.pendingUpsertBookmarkIds = [];
      syncMeta.bookmarksKnownRemoteIds = bookmarks.map((b) => b.id);
      persistSyncMeta();

      const nowStr = new Date().toLocaleTimeString("ko-KR", { hour: "2-digit", minute: "2-digit" });
      $("syncStatusText").textContent = `동기화 완료 · ${nowStr} (${trips.length}개 여행)`;
      renderAll();
      if (!$("bookmarkModal").classList.contains("hidden")) {
        updateBookmarkModalHeader();
        renderBookmarkList();
      }
    } catch (err) {
      $("syncStatusText").textContent = `동기화 오류: ${err.message}`;
      toast(`동기화 오류: ${err.message}`);
    } finally {
      isSyncing = false;
    }
  }

  async function pushTripToRemote(trip, knownSha = null) {
    if (!settings.token || !settings.repo) return;
    const repo = settings.repo.trim();
    const branch = settings.branch.trim() || "main";
    const path = `trips/${encodeURIComponent(trip.id)}.json`;
    const newSha = await putContentWithRetry(
      repo,
      branch,
      path,
      textToBase64(JSON.stringify(trip, null, 2)),
      `Sync trip ${trip.title} from ${settings.deviceName}`,
      knownSha || syncMeta.remoteShas[trip.id] || null,
    );
    if (newSha) {
      syncMeta.remoteShas[trip.id] = newSha;
      syncMeta.pendingUploadIds = syncMeta.pendingUploadIds.filter((id) => id !== trip.id);
      persistSyncMeta();
    }
  }

  async function deleteTripFromRemote(tripId) {
    if (!settings.token || !settings.repo) return;
    const repo = settings.repo.trim();
    const branch = settings.branch.trim() || "main";
    const path = `trips/${encodeURIComponent(tripId)}.json`;
    await deleteContentWithRetry(
      repo,
      branch,
      path,
      `Delete trip ${tripId} from ${settings.deviceName}`,
      syncMeta.remoteShas[tripId] || null,
    );
    delete syncMeta.remoteShas[tripId];
    syncMeta.pendingDeleteIds = syncMeta.pendingDeleteIds.filter((id) => id !== tripId);
    persistSyncMeta();
  }

  async function pushBookmarksToRemote() {
    persistCachedBookmarks();
    if (!settings.token || !settings.repo) return;
    const repo = settings.repo.trim();
    const branch = settings.branch.trim() || "main";

    // 원격 최신 목록을 먼저 확인해 다른 기기의 변경분과 안전하게 병합 후 업로드
    let remoteBmList = null;
    let remoteBmSha = "";
    try {
      const bmRes = await ghFetch(`https://api.github.com/repos/${repo}/contents/bookmarks.json?ref=${encodeURIComponent(branch)}`);
      if (bmRes?.content) {
        remoteBmSha = bmRes.sha || "";
        const parsed = JSON.parse(base64ToText(bmRes.content));
        if (Array.isArray(parsed)) remoteBmList = parsed;
      }
    } catch (err) {
      if (err?.status !== 404) throw err;
    }

    const bmMerge = mergeBookmarksTwoWay(bookmarks, remoteBmList, syncMeta);
    bookmarks = bmMerge.merged;
    persistCachedBookmarks();

    const newSha = await putContentWithRetry(
      repo,
      branch,
      "bookmarks.json",
      textToBase64(JSON.stringify(bookmarks, null, 2)),
      `Sync bookmarks from ${settings.deviceName}`,
      remoteBmSha || syncMeta.bookmarksRemoteSha || null,
    );
    syncMeta.bookmarksRemoteSha = newSha;
    syncMeta.bookmarksPendingUpload = false;
    syncMeta.pendingDeleteBookmarkIds = [];
    syncMeta.pendingUpsertBookmarkIds = [];
    syncMeta.bookmarksKnownRemoteIds = bookmarks.map((b) => b.id);
    persistSyncMeta();
  }

  async function saveTripAndSync(trip) {
    trip.updatedAtMs = Date.now();
    const idx = trips.findIndex((t) => t.id === trip.id);
    if (idx >= 0) trips[idx] = trip;
    else trips.unshift(trip);
    if (!syncMeta.pendingUploadIds.includes(trip.id)) {
      syncMeta.pendingUploadIds.push(trip.id);
    }
    syncMeta.pendingDeleteIds = syncMeta.pendingDeleteIds.filter((id) => id !== trip.id);
    persistSyncMeta();
    persistCachedTrips();
    renderAll();

    try {
      await pushTripToRemote(trip);
      const nowStr = new Date().toLocaleTimeString("ko-KR", { hour: "2-digit", minute: "2-digit" });
      $("syncStatusText").textContent = `저장 및 동기화 완료 · ${nowStr}`;
    } catch (err) {
      toast(`원격 저장 실패 (다음 동기화 시 재시도): ${err.message}`);
    }
  }

  function currentTrip() {
    return trips.find((t) => t.id === selectedTripId) || null;
  }

  function spotsForDay(trip, day) {
    return (trip.spots || [])
      .filter((s) => s.dayNumber === day)
      .sort((a, b) => (a.orderIndex - b.orderIndex) || String(a.startTime).localeCompare(String(b.startTime)));
  }

  // 렌더링
  function renderAll() {
    renderTripList();
    renderTripDetail();
    renderMap();
  }

  function renderTripList() {
    const q = $("tripSearchInput").value.trim().toLowerCase();
    const listEl = $("tripList");
    listEl.innerHTML = "";
    const filtered = trips.filter((t) =>
      !q || (t.title || "").toLowerCase().includes(q) || (t.destination || "").toLowerCase().includes(q)
    );
    for (const t of filtered) {
      const div = document.createElement("div");
      div.className = "trip-item" + (t.id === selectedTripId ? " active" : "");
      div.innerHTML = `
        <div class="trip-item-title">${escapeHtml(t.title)}</div>
        <div class="trip-item-meta">${escapeHtml(t.destination)} · ${t.dayCount}일 · 장소 ${(t.spots || []).length}곳</div>
      `;
      div.onclick = () => {
        selectedTripId = t.id;
        selectedDay = 1;
        renderAll();
      };
      listEl.appendChild(div);
    }
  }

  function renderTripDetail() {
    const trip = currentTrip();
    if (!trip) {
      $("noTripSelected").classList.remove("hidden");
      $("tripDetailContainer").classList.add("hidden");
      return;
    }
    $("noTripSelected").classList.add("hidden");
    $("tripDetailContainer").classList.remove("hidden");

    const banner = $("tripBanner");
    banner.style.background = COVER_COLORS[(trip.coverColorIndex || 0) % COVER_COLORS.length];
    $("tripTitleHeading").textContent = trip.title;
    $("tripMetaLine").textContent = `${trip.destination} · ${trip.startDate} (${trip.dayCount}일) · ${trip.travelerCount || 1}명`;

    if (trip.notes) {
      $("tripNotesBox").textContent = trip.notes;
      $("tripNotesBox").classList.remove("hidden");
    } else {
      $("tripNotesBox").classList.add("hidden");
    }

    // 일차 탭
    const dayTabsEl = $("dayTabs");
    dayTabsEl.innerHTML = "";
    const allBtn = document.createElement("button");
    allBtn.className = "day-pill" + (selectedDay === 0 ? " active" : "");
    if (selectedDay === 0) allBtn.style.background = "#1D6FA5";
    allBtn.textContent = `전체 (${(trip.spots || []).length})`;
    allBtn.onclick = () => { selectedDay = 0; renderTripDetail(); renderMap(); };
    dayTabsEl.appendChild(allBtn);

    for (let d = 1; d <= (trip.dayCount || 1); d++) {
      const btn = document.createElement("button");
      const cnt = spotsForDay(trip, d).length;
      btn.className = "day-pill" + (selectedDay === d ? " active" : "");
      if (selectedDay === d) btn.style.background = dayColor(d);
      btn.textContent = `${formatDayLabel(trip.startDate, d)} (${cnt})`;
      btn.onclick = () => { selectedDay = d; renderTripDetail(); renderMap(); };
      dayTabsEl.appendChild(btn);
    }

    const addDayBtn = document.createElement("button");
    addDayBtn.className = "day-pill";
    addDayBtn.textContent = "+ Day 추가";
    addDayBtn.onclick = async () => {
      if ((trip.dayCount || 1) >= 30) return toast("여행 일수는 최대 30일까지 추가할 수 있습니다.");
      trip.dayCount = Math.min(30, (trip.dayCount || 1) + 1);
      selectedDay = trip.dayCount;
      await saveTripAndSync(trip);
    };
    dayTabsEl.appendChild(addDayBtn);

    // 뷰 전환
    $("timelineView").classList.toggle("hidden", activeView !== "timeline");
    $("budgetView").classList.toggle("hidden", activeView !== "budget");

    if (activeView === "timeline") renderTimeline(trip);
    else renderBudgetAndChecklist(trip);
  }

  function renderTimeline(trip) {
    const listEl = $("spotTimelineList");
    listEl.innerHTML = "";

    const showAllDays = selectedDay === 0 || isPrintingWithMaps;
    const daysToShow = showAllDays
      ? Array.from({ length: trip.dayCount || 1 }, (_, i) => i + 1)
      : [selectedDay];

    let totalRendered = 0;
    for (const day of daysToShow) {
      const daySpots = spotsForDay(trip, day);
      if (showAllDays) {
        const hdr = document.createElement("div");
        hdr.className = "day-section-head";
        hdr.style.color = dayColor(day);
        hdr.innerHTML = `<span>${formatDayLabel(trip.startDate, day)} (${daySpots.length}곳)</span>`;
        listEl.appendChild(hdr);
      }

      if (isPrintingWithMaps) {
        const printMapEl = buildPrintDayMapElement(day, daySpots, dayColor(day));
        if (printMapEl) listEl.appendChild(printMapEl);
      }

      daySpots.forEach((spot, idx) => {
        totalRendered++;
        const card = document.createElement("div");
        card.className = "spot-card";
        const color = dayColor(spot.dayNumber);
        const durText = Number(spot.durationMinutes) > 0 ? `<div class="spot-time">${Number(spot.durationMinutes)}분</div>` : "";
        card.innerHTML = `
          <div class="spot-seq-col">
            <div class="spot-seq-badge" style="background:${color}">${idx + 1}</div>
            <div class="spot-time">${escapeHtml(spot.startTime || "")}</div>
            ${durText}
          </div>
          <div class="spot-body">
            <div class="spot-top-row">
              <div>
                <span class="spot-cat" style="color:${color}">${CATEGORY_LABELS[spot.category] || "관광지"}</span>
              </div>
              <input type="checkbox" ${spot.isCompleted ? "checked" : ""} class="no-print" />
            </div>
            <div class="spot-title ${spot.isCompleted ? "done" : ""}">${escapeHtml(spot.title)}</div>
            ${spot.address ? `<div class="spot-sub">${escapeHtml(spot.address)}</div>` : ""}
            ${spot.memo ? `<div class="spot-memo">${escapeHtml(spot.memo)}</div>` : ""}
            ${(spot.memoImages && spot.memoImages.length) ? `<div class="spot-memo-imgs">${spot.memoImages.map((src) => `<div class="memo-thumb-wrap"><img src="${src}" alt="메모 사진" data-zoom-img /></div>`).join("")}</div>` : ""}
            ${spot.estimatedCostWon > 0 ? `<div class="spot-cost">예상 경비: ${formatWon(spot.estimatedCostWon)}</div>` : ""}
            <div class="spot-actions no-print">
              <button class="btn btn-sm" data-act="gmaps">🗺️ 구글맵</button>
              <div>
                <button class="btn btn-sm" data-act="bm" title="북마크에 저장">⭐</button>
                <button class="btn btn-sm" data-act="up">↑</button>
                <button class="btn btn-sm" data-act="down">↓</button>
                <button class="btn btn-sm" data-act="edit">수정</button>
                <button class="btn btn-sm" data-act="del">삭제</button>
              </div>
            </div>
          </div>
        `;

        card.querySelectorAll("[data-zoom-img]").forEach((imgEl) => {
          imgEl.onclick = () => {
            $("photoLightboxImg").src = imgEl.src;
            $("photoLightbox").classList.remove("hidden");
          };
        });
        card.querySelector("input[type=checkbox]").onchange = async () => {
          spot.isCompleted = !spot.isCompleted;
          await saveTripAndSync(trip);
        };
        card.querySelector('[data-act="gmaps"]').onclick = () => openSpotGoogleMaps(spot);
        card.querySelector('[data-act="bm"]').onclick = async () => {
          const groupTag = (trip.destination || "").trim();
          await upsertBookmarkItem({
            id: uuid(),
            name: spot.title,
            category: spot.category || "SIGHTSEEING",
            groupName: groupTag,
            address: spot.address || "",
            latitude: hasCoords(spot) ? spot.latitude : null,
            longitude: hasCoords(spot) ? spot.longitude : null,
            memo: spot.memo || "",
            imageUrl: spot.imageUrl || "",
            googleMapsUrl: spot.googleMapsUrl || "",
            createdAtMs: Date.now(),
          });
          toast(groupTag ? `'${spot.title}' 북마크 저장 완료 (${groupTag})` : `'${spot.title}' 북마크 저장 완료`);
        };
        card.querySelector('[data-act="up"]').onclick = () => moveSpot(trip, spot, -1);
        card.querySelector('[data-act="down"]').onclick = () => moveSpot(trip, spot, 1);
        card.querySelector('[data-act="edit"]').onclick = () => openSpotModal(spot);
        card.querySelector('[data-act="del"]').onclick = async () => {
          if (!confirm(`'${spot.title}' 장소를 Day ${spot.dayNumber} 일정에서 삭제할까요?`)) return;
          trip.spots = normalizeSpotOrder((trip.spots || []).filter((s) => s.id !== spot.id));
          await saveTripAndSync(trip);
        };
        listEl.appendChild(card);

        const nextSpot = daySpots[idx + 1];
        if (nextSpot) {
          const activeMode = spot.nextTravelMode || "transit";
          const conn = document.createElement("div");
          conn.className = "connector-row";
          const dist = (hasCoords(spot) && hasCoords(nextSpot))
            ? estimateMoveText(haversineMeters(spot.latitude, spot.longitude, nextSpot.latitude, nextSpot.longitude), activeMode)
            : (activeMode === "driving" ? "차량 이동" : activeMode === "walking" ? "도보 이동" : "대중교통 이동");
          conn.innerHTML = `
            <div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap;">
              <span>↓ ${dist}</span>
              <span class="mode-pills no-print">
                <button class="mode-pill ${activeMode === "transit" ? "active" : ""}" data-mode="transit">대중교통</button>
                <button class="mode-pill ${activeMode === "driving" ? "active" : ""}" data-mode="driving">차량</button>
                <button class="mode-pill ${activeMode === "walking" ? "active" : ""}" data-mode="walking">도보</button>
              </span>
            </div>
            <button class="btn btn-sm no-print" data-dir>구글맵 길찾기</button>
          `;
          conn.querySelectorAll("[data-mode]").forEach((mBtn) => {
            mBtn.onclick = async () => {
              spot.nextTravelMode = mBtn.dataset.mode;
              await saveTripAndSync(trip);
            };
          });
          conn.querySelector("[data-dir]").onclick = () => openDirectionsGoogleMaps(spot, nextSpot);
          listEl.appendChild(conn);
        }
      });
    }

    if (totalRendered === 0) {
      listEl.innerHTML = `<div class="card muted">등록된 장소가 없습니다. <strong>＋ 장소 추가</strong>를 눌러 일정을 채워보세요.</div>`;
    }
  }

  // PDF/인쇄용 일차별 정적 동선 지도 (Web Mercator 타일 <img> + SVG 경로/번호 핀, CORS 안전)
  const PRINT_MAP_W = 720;
  const PRINT_MAP_H = 220;
  const PRINT_TILE_SIZE = 256;

  function latLngToWorldPixel(lat, lng, zoom) {
    const clampedLat = Math.max(-85.05112878, Math.min(85.05112878, lat));
    const scale = PRINT_TILE_SIZE * Math.pow(2, zoom);
    const x = ((lng + 180) / 360) * scale;
    const sinLat = Math.sin((clampedLat * Math.PI) / 180);
    const y = (0.5 - Math.log((1 + sinLat) / (1 - sinLat)) / (4 * Math.PI)) * scale;
    return { x, y };
  }

  function computePrintMapViewport(coords, widthPx = PRINT_MAP_W, heightPx = PRINT_MAP_H, paddingPx = 40) {
    if (!coords.length) return null;
    if (coords.length === 1) {
      const p = latLngToWorldPixel(coords[0].lat, coords[0].lng, 14);
      return { zoom: 14, centerX: p.x, centerY: p.y, widthPx, heightPx };
    }
    const usableW = Math.max(64, widthPx - paddingPx * 2);
    const usableH = Math.max(64, heightPx - paddingPx * 2);
    for (let z = 16; z >= 2; z--) {
      let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity;
      for (const c of coords) {
        const p = latLngToWorldPixel(c.lat, c.lng, z);
        if (p.x < minX) minX = p.x;
        if (p.x > maxX) maxX = p.x;
        if (p.y < minY) minY = p.y;
        if (p.y > maxY) maxY = p.y;
      }
      const spanX = maxX - minX;
      const spanY = maxY - minY;
      if ((spanX <= usableW && spanY <= usableH) || z === 2) {
        if (spanX < 1 && spanY < 1) {
          const p = latLngToWorldPixel(coords[0].lat, coords[0].lng, 14);
          return { zoom: 14, centerX: p.x, centerY: p.y, widthPx, heightPx };
        }
        return { zoom: z, centerX: (minX + maxX) / 2, centerY: (minY + maxY) / 2, widthPx, heightPx };
      }
    }
    return null;
  }

  function buildPrintDayMapElement(day, daySpots, color) {
    const indexed = [];
    daySpots.forEach((spot, idx) => {
      if (hasCoords(spot)) {
        indexed.push({ seq: idx + 1, lat: spot.latitude, lng: spot.longitude, title: spot.title || "" });
      }
    });
    if (!indexed.length) return null;

    const vp = computePrintMapViewport(indexed, PRINT_MAP_W, PRINT_MAP_H, 40);
    if (!vp) return null;

    const wrap = document.createElement("div");
    wrap.className = "print-day-map";

    const leftWorld = vp.centerX - vp.widthPx / 2;
    const topWorld = vp.centerY - vp.heightPx / 2;
    const rightWorld = vp.centerX + vp.widthPx / 2;
    const bottomWorld = vp.centerY + vp.heightPx / 2;
    const tileCount = 1 << vp.zoom;
    const minTileX = Math.floor(leftWorld / PRINT_TILE_SIZE);
    const maxTileX = Math.floor(rightWorld / PRINT_TILE_SIZE);
    const minTileY = Math.max(0, Math.floor(topWorld / PRINT_TILE_SIZE));
    const maxTileY = Math.min(tileCount - 1, Math.floor(bottomWorld / PRINT_TILE_SIZE));

    for (let ty = minTileY; ty <= maxTileY; ty++) {
      for (let tx = minTileX; tx <= maxTileX; tx++) {
        const wrappedX = ((tx % tileCount) + tileCount) % tileCount;
        const img = document.createElement("img");
        img.className = "print-day-map-tile";
        img.alt = "";
        img.decoding = "sync";
        img.src = `https://mt1.google.com/vt/lyrs=m&hl=ko&scale=2&x=${wrappedX}&y=${ty}&z=${vp.zoom}`;
        img.onerror = function () {
          if (!this.dataset.osmFallback) {
            this.dataset.osmFallback = "1";
            this.src = `https://tile.openstreetmap.org/${vp.zoom}/${wrappedX}/${ty}.png`;
          } else {
            this.style.display = "none";
          }
        };
        const destLeft = tx * PRINT_TILE_SIZE - leftWorld;
        const destTop = ty * PRINT_TILE_SIZE - topWorld;
        img.style.left = `${(destLeft / vp.widthPx) * 100}%`;
        img.style.top = `${(destTop / vp.heightPx) * 100}%`;
        img.style.width = `${(PRINT_TILE_SIZE / vp.widthPx) * 100}%`;
        img.style.height = `${(PRINT_TILE_SIZE / vp.heightPx) * 100}%`;
        wrap.appendChild(img);
      }
    }

    const pts = indexed.map((item) => {
      const w = latLngToWorldPixel(item.lat, item.lng, vp.zoom);
      return {
        seq: item.seq,
        x: Math.max(16, Math.min(vp.widthPx - 16, w.x - leftWorld)),
        y: Math.max(16, Math.min(vp.heightPx - 16, w.y - topWorld)),
      };
    });

    const svgParts = [];
    if (pts.length >= 2) {
      const pointStr = pts.map((p) => `${p.x.toFixed(1)},${p.y.toFixed(1)}`).join(" ");
      svgParts.push(`<polyline points="${pointStr}" fill="none" stroke="rgba(255,255,255,0.9)" stroke-width="6.5" stroke-linecap="round" stroke-linejoin="round" />`);
      svgParts.push(`<polyline points="${pointStr}" fill="none" stroke="${escapeHtml(color)}" stroke-width="3.8" stroke-dasharray="10,7" stroke-linecap="round" stroke-linejoin="round" />`);
    }
    for (const p of pts) {
      const label = String(p.seq);
      const fontSize = label.length >= 3 ? 9 : 11;
      svgParts.push(
        `<g>` +
        `<circle cx="${p.x.toFixed(1)}" cy="${(p.y + 1.8).toFixed(1)}" r="12" fill="rgba(0,0,0,0.28)" />` +
        `<circle cx="${p.x.toFixed(1)}" cy="${p.y.toFixed(1)}" r="11.5" fill="#ffffff" />` +
        `<circle cx="${p.x.toFixed(1)}" cy="${p.y.toFixed(1)}" r="9.2" fill="${escapeHtml(color)}" />` +
        `<text x="${p.x.toFixed(1)}" y="${(p.y + 3.8).toFixed(1)}" text-anchor="middle" fill="#ffffff" font-size="${fontSize}" font-weight="700" font-family="sans-serif">${escapeHtml(label)}</text>` +
        `</g>`
      );
    }

    const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    svg.setAttribute("class", "print-day-map-svg");
    svg.setAttribute("viewBox", `0 0 ${vp.widthPx} ${vp.heightPx}`);
    svg.innerHTML = svgParts.join("");
    wrap.appendChild(svg);

    const pill = document.createElement("div");
    pill.className = "print-day-map-pill";
    pill.innerHTML = `<span class="print-day-map-dot" style="background:${escapeHtml(color)}"></span><span>Day ${day} 동선 (${indexed.length}곳)</span>`;
    wrap.appendChild(pill);

    return wrap;
  }

  function waitForPrintMapImages(maxWaitMs = 3500) {
    const imgs = Array.from(document.querySelectorAll(".print-day-map img"));
    if (!imgs.length) return Promise.resolve();
    const waitAll = Promise.all(
      imgs.map((img) => {
        if (img.complete) return Promise.resolve();
        return new Promise((resolve) => {
          const done = () => resolve();
          img.addEventListener("load", done, { once: true });
          img.addEventListener("error", done, { once: true });
        });
      })
    );
    return Promise.race([waitAll, new Promise((resolve) => setTimeout(resolve, maxWaitMs))]);
  }

  async function printTripWithDayMaps() {
    const trip = currentTrip();
    if (!trip) return toast("인쇄할 여행을 먼저 선택해 주세요.");
    const prevSelectedDay = selectedDay;
    const prevActiveView = activeView;

    isPrintingWithMaps = true;
    selectedDay = 0;
    activeView = "timeline";
    renderTripDetail();

    toast("일차별 동선 지도를 준비하는 중...");
    await waitForPrintMapImages(3500);

    let restored = false;
    const mql = window.matchMedia ? window.matchMedia("print") : null;
    const onMediaChange = (e) => {
      if (!e.matches) cleanup();
    };
    const cleanup = () => {
      if (restored) return;
      restored = true;
      if (mql) {
        if (mql.removeEventListener) mql.removeEventListener("change", onMediaChange);
        else if (mql.removeListener) mql.removeListener(onMediaChange);
      }
      isPrintingWithMaps = false;
      selectedDay = prevSelectedDay;
      activeView = prevActiveView;
      renderTripDetail();
    };
    window.addEventListener("afterprint", cleanup, { once: true });
    if (mql) {
      if (mql.addEventListener) mql.addEventListener("change", onMediaChange);
      else if (mql.addListener) mql.addListener(onMediaChange);
    }
    window.print();
  }

  async function moveSpot(trip, spot, delta) {
    const daySpots = spotsForDay(trip, spot.dayNumber);
    const idx = daySpots.findIndex((s) => s.id === spot.id);
    const swapIdx = idx + delta;
    if (idx < 0 || swapIdx < 0 || swapIdx >= daySpots.length) return;
    [daySpots[idx], daySpots[swapIdx]] = [daySpots[swapIdx], daySpots[idx]];
    daySpots.forEach((s, i) => { s.orderIndex = i; });
    await saveTripAndSync(trip);
  }

  function renderBudgetAndChecklist(trip) {
    const total = (trip.spots || []).reduce((acc, s) => acc + Number(s.estimatedCostWon || 0), 0);
    const perPerson = Math.round(total / Math.max(1, trip.travelerCount || 1));
    let html = `<div><strong>총 예상 지출:</strong> ${formatWon(total)} (1인당 ${formatWon(perPerson)})</div>`;
    if (trip.budgetWon > 0) {
      html += `<div class="muted">목표 예산: ${formatWon(trip.budgetWon)}</div>`;
    }
    for (let d = 1; d <= (trip.dayCount || 1); d++) {
      const dc = spotsForDay(trip, d).reduce((acc, s) => acc + Number(s.estimatedCostWon || 0), 0);
      html += `<div>• Day ${d}: ${formatWon(dc)}</div>`;
    }
    $("budgetSummaryContent").innerHTML = html;

    const clEl = $("checklistItems");
    clEl.innerHTML = "";
    for (const item of trip.checklist || []) {
      const row = document.createElement("div");
      row.className = "check-row";
      row.innerHTML = `
        <label style="display:flex;align-items:center;gap:8px;cursor:pointer;">
          <input type="checkbox" ${item.isChecked ? "checked" : ""} />
          <span style="${item.isChecked ? "text-decoration:line-through;color:var(--muted)" : ""}">${escapeHtml(item.title)}</span>
        </label>
        <button class="btn btn-sm">삭제</button>
      `;
      row.querySelector("input").onchange = async () => {
        item.isChecked = !item.isChecked;
        await saveTripAndSync(trip);
      };
      row.querySelector("button").onclick = async () => {
        trip.checklist = (trip.checklist || []).filter((c) => c.id !== item.id);
        await saveTripAndSync(trip);
      };
      clEl.appendChild(row);
    }
  }

  function setMapPickMode(active) {
    isPickingSpotLocation = active;
    $("mapPickBanner").classList.toggle("hidden", !active);
    $("mapPane").classList.toggle("picking-location", active);
    if (active) {
      $("spotModal").classList.add("hidden");
      if (window.innerWidth <= 1080) {
        $("workspace").classList.add("mobile-map-open");
      }
      scheduleMapInvalidate();
      toast("지도를 클릭해 위치를 선택하세요.");
    } else {
      if (window.innerWidth <= 1080) {
        $("workspace").classList.remove("mobile-map-open");
      }
    }
  }

  // Leaflet 동선 지도
  function ensureMap() {
    if (mapInstance || typeof L === "undefined") return;
    mapInstance = L.map("mapContainer").setView([37.5665, 126.9780], 12);

    const googleRoad = L.tileLayer("https://mt{s}.google.com/vt/lyrs=m&hl=ko&scale=2&x={x}&y={y}&z={z}", {
      subdomains: ["0", "1", "2", "3"],
      attribution: "&copy; Google Maps",
      maxZoom: 20,
    });
    const googleHybrid = L.tileLayer("https://mt{s}.google.com/vt/lyrs=y&hl=ko&scale=2&x={x}&y={y}&z={z}", {
      subdomains: ["0", "1", "2", "3"],
      attribution: "&copy; Google Maps",
      maxZoom: 20,
    });
    const osmStandard = L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
      attribution: "&copy; OpenStreetMap",
      maxZoom: 19,
    });
    const esriStreet = L.tileLayer("https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}", {
      attribution: "&copy; Esri",
      maxZoom: 19,
    });

    googleRoad.addTo(mapInstance);
    L.control.layers({
      "구글 지도 (한글)": googleRoad,
      "구글 위성": googleHybrid,
      "OpenStreetMap": osmStandard,
      "Esri 도로지도": esriStreet,
    }).addTo(mapInstance);

    mapLayerGroup = L.layerGroup().addTo(mapInstance);

    mapInstance.on("click", async (e) => {
      if (!isPickingSpotLocation) return;
      const lat = Number(e.latlng.lat.toFixed(6));
      const lng = Number(e.latlng.lng.toFixed(6));
      $("mSpotLat").value = lat;
      $("mSpotLng").value = lng;
      setMapPickMode(false);
      $("spotModal").classList.remove("hidden");
      toast(`지도 좌표(${lat}, ${lng})가 입력되었습니다.`);

      if (!$("mSpotAddress").value.trim()) {
        try {
          const resp = await fetch(`https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=${lat}&lon=${lng}&accept-language=ko,en`);
          const info = await resp.json();
          if (info?.display_name && !$("mSpotAddress").value.trim()) {
            $("mSpotAddress").value = info.display_name;
          }
          if (info?.name && !$("mSpotTitle").value.trim()) {
            $("mSpotTitle").value = info.name;
          }
        } catch (_) {}
      }
    });
  }

  function renderMap() {
    ensureMap();
    if (!mapInstance || !mapLayerGroup) return;
    mapLayerGroup.clearLayers();
    const trip = currentTrip();
    if (!trip) return;

    const spots = selectedDay === 0
      ? (trip.spots || [])
      : spotsForDay(trip, selectedDay);
    const valid = spots.filter((s) => hasCoords(s));

    $("mapTitle").textContent = selectedDay === 0 ? "전체 동선 지도" : `Day ${selectedDay} 동선 지도`;
    if (valid.length === 0) return;

    const bounds = [];
    const byDay = {};
    for (const s of valid) {
      byDay[s.dayNumber] = byDay[s.dayNumber] || [];
      byDay[s.dayNumber].push(s);
    }

    for (const [dayStr, list] of Object.entries(byDay)) {
      list.sort((a, b) => (Number(a.orderIndex ?? 0) - Number(b.orderIndex ?? 0)) || String(a.startTime || "").localeCompare(String(b.startTime || "")));
      const color = dayColor(Number(dayStr));
      const latlngs = list.map((s) => [s.latitude, s.longitude]);
      if (latlngs.length > 1) {
        L.polyline(latlngs, { color, weight: 4, dashArray: "8, 6", opacity: 0.85 }).addTo(mapLayerGroup);
      }
      list.forEach((s, idx) => {
        bounds.push([s.latitude, s.longitude]);
        const icon = L.divIcon({
          className: "",
          html: `<div style="width:26px;height:26px;border-radius:50%;background:${color};color:#fff;font-weight:700;font-size:12px;display:flex;align-items:center;justify-content:center;border:2px solid #fff;box-shadow:0 2px 6px rgba(0,0,0,0.3);">${idx + 1}</div>`,
          iconSize: [26, 26],
          iconAnchor: [13, 13],
        });
        L.marker([s.latitude, s.longitude], { icon })
          .bindPopup(`<strong>Day ${s.dayNumber} · ${escapeHtml(s.title)}</strong><br/>${escapeHtml(s.startTime || "")} ${escapeHtml(s.address || "")}`)
          .addTo(mapLayerGroup);
      });
    }

    if (bounds.length === 1) mapInstance.setView(bounds[0], 14);
    else if (bounds.length > 1) mapInstance.fitBounds(bounds, { padding: [32, 32] });
  }

  // Google Maps 열기
  function openSpotGoogleMaps(spot) {
    const q = hasCoords(spot)
      ? `${spot.latitude},${spot.longitude}`
      : encodeURIComponent(`${spot.title} ${spot.address || ""}`.trim());
    window.open(`https://www.google.com/maps/search/?api=1&query=${q}`, "_blank");
  }

  function openDirectionsGoogleMaps(from, to) {
    const o = hasCoords(from) ? `${from.latitude},${from.longitude}` : encodeURIComponent(from.title);
    const d = hasCoords(to) ? `${to.latitude},${to.longitude}` : encodeURIComponent(to.title);
    const mode = ["transit", "driving", "walking"].includes(from.nextTravelMode) ? from.nextTravelMode : "transit";
    window.open(`https://www.google.com/maps/dir/?api=1&origin=${o}&destination=${d}&travelmode=${mode}`, "_blank");
  }

  function openDayRouteGoogleMaps() {
    const trip = currentTrip();
    if (!trip) return;
    const list = selectedDay === 0
      ? Array.from({ length: trip.dayCount || 1 }, (_, i) => i + 1).flatMap((d) => spotsForDay(trip, d))
      : spotsForDay(trip, selectedDay);
    if (!list.length) return toast("경로를 열 수 있는 장소가 없습니다.");
    if (list.length === 1) return openSpotGoogleMaps(list[0]);
    const q = (s) => hasCoords(s) ? `${s.latitude},${s.longitude}` : `${s.title} ${s.address || ""}`.trim();
    const origin = encodeURIComponent(q(list[0]));
    const dest = encodeURIComponent(q(list[list.length - 1]));
    const wp = list.slice(1, -1).slice(0, 9).map((s) => q(s)).join("|");
    const mode = ["transit", "driving", "walking"].includes(list[0].nextTravelMode) ? list[0].nextTravelMode : "transit";
    const url = `https://www.google.com/maps/dir/?api=1&origin=${origin}&destination=${dest}${wp ? `&waypoints=${encodeURIComponent(wp)}` : ""}&travelmode=${mode}`;
    window.open(url, "_blank");
  }

  // 모달 핸들러
  function openTripModal(trip = null) {
    editingTripId = trip ? trip.id : null;
    $("tripModalTitle").textContent = trip ? "여행 정보 수정" : "새 여행 만들기";
    $("mTripTitle").value = trip?.title || "";
    $("mTripDest").value = trip?.destination || "";
    $("mTripStart").value = trip?.startDate || new Date().toISOString().slice(0, 10);
    $("mTripDays").value = trip?.dayCount || 3;
    $("mTripTravelers").value = trip?.travelerCount || 2;
    $("mTripBudget").value = trip?.budgetWon || 0;
    $("mTripColor").value = String(trip?.coverColorIndex || 0);
    $("mTripNotes").value = trip?.notes || "";
    $("tripModal").classList.remove("hidden");
  }

  function openSpotModal(spot = null) {
    const trip = currentTrip();
    if (!trip) return;
    editingSpotId = spot ? spot.id : null;
    editingSpotMemoImages = [...(spot?.memoImages || [])];
    $("spotModalTitle").textContent = spot ? "장소 수정" : "장소 추가";
    $("mSpotSearch").value = "";
    $("spotSearchResults").classList.add("hidden");
    $("mSpotGmapsLink").value = "";
    $("mSpotDay").value = spot?.dayNumber || (selectedDay > 0 ? selectedDay : 1);
    $("mSpotTime").value = spot?.startTime || "10:00";
    $("mSpotDuration").value = spot?.durationMinutes || 60;
    $("mSpotTitle").value = spot?.title || "";
    $("mSpotCategory").value = spot?.category || "SIGHTSEEING";
    $("mSpotAddress").value = spot?.address || "";
    $("mSpotLat").value = spot?.latitude ?? "";
    $("mSpotLng").value = spot?.longitude ?? "";
    $("mSpotCost").value = spot?.estimatedCostWon || 0;
    $("mSpotMemo").value = spot?.memo || "";
    $("mSpotMemoImgInput").value = "";
    renderSpotMemoImgPreview();
    $("spotModal").classList.remove("hidden");
  }

  function renderSpotMemoImgPreview() {
    const box = $("mSpotMemoImgPreview");
    box.innerHTML = "";
    editingSpotMemoImages.forEach((src, idx) => {
      const wrap = document.createElement("div");
      wrap.className = "memo-thumb-wrap";
      wrap.innerHTML = `<img src="${src}" alt="첨부" /><button class="memo-thumb-del" type="button">✕</button>`;
      wrap.querySelector("button").onclick = () => {
        editingSpotMemoImages.splice(idx, 1);
        renderSpotMemoImgPreview();
      };
      box.appendChild(wrap);
    });
  }

  async function compressImageFileToDataUrl(file) {
    return new Promise((resolve) => {
      const reader = new FileReader();
      reader.onload = () => {
        const img = new Image();
        img.onload = () => {
          const maxDim = 960;
          const ratio = Math.min(maxDim / img.width, maxDim / img.height, 1);
          const canvas = document.createElement("canvas");
          canvas.width = Math.max(1, Math.round(img.width * ratio));
          canvas.height = Math.max(1, Math.round(img.height * ratio));
          canvas.getContext("2d").drawImage(img, 0, 0, canvas.width, canvas.height);
          resolve(canvas.toDataURL("image/jpeg", 0.75));
        };
        img.onerror = () => resolve(null);
        img.src = reader.result;
      };
      reader.onerror = () => resolve(null);
      reader.readAsDataURL(file);
    });
  }

  const DEFAULT_BM_GROUP_SUGGESTIONS = ["국내 여행", "해외 여행", "맛집 후보", "카페", "숙소 후보"];

  function getExistingBookmarkGroups() {
    const set = new Set();
    for (const b of bookmarks) {
      const g = (b.groupName || "").trim();
      if (g) set.add(g);
    }
    return Array.from(set).sort((a, b) => a.localeCompare(b, "ko"));
  }

  function refreshBookmarkGroupSuggestions() {
    const dl = $("bmGroupSuggestions");
    if (!dl) return;
    const all = Array.from(new Set([...getExistingBookmarkGroups(), ...DEFAULT_BM_GROUP_SUGGESTIONS]));
    dl.innerHTML = all.map((g) => `<option value="${escapeHtml(g)}"></option>`).join("");
  }

  function getActiveConcreteBmGroup() {
    return (selectedBmGroup !== "__ALL__" && selectedBmGroup !== "__UNGROUPED__") ? selectedBmGroup : "";
  }

  async function renameBookmarkGroup(oldName, newName) {
    const src = (oldName || "").trim();
    const dst = (newName || "").trim();
    if (!src || src === dst) return;
    const updatedIds = [];
    bookmarks = bookmarks.map((b) => {
      if ((b.groupName || "").trim() === src) {
        updatedIds.push(b.id);
        return { ...b, groupName: dst };
      }
      return b;
    });
    if (!updatedIds.length) return;
    if (selectedBmGroup === src) {
      selectedBmGroup = dst || "__UNGROUPED__";
    }
    syncMeta.bookmarksPendingUpload = true;
    syncMeta.pendingUpsertBookmarkIds = Array.from(new Set([...syncMeta.pendingUpsertBookmarkIds, ...updatedIds]));
    persistSyncMeta();
    persistCachedBookmarks();
    updateBookmarkModalHeader();
    renderBookmarkList();
    toast(dst ? `'${src}' 카테고리를 '${dst}'(으)로 변경했습니다.` : `'${src}' 카테고리를 해제했습니다.`);
    try {
      await pushBookmarksToRemote();
    } catch (err) {
      toast(`북마크 카테고리 동기화 실패 (다음 동기화 시 재시도): ${err.message}`);
    }
  }

  function updateBookmarkModalHeader() {
    $("bookmarkModalTitle").textContent = bookmarkPickMode
      ? "북마크에서 장소 불러오기"
      : `저장된 장소 북마크 (${bookmarks.length})`;
  }

  function resetBookmarkForm() {
    editingBookmarkId = null;
    $("bmDirectName").value = "";
    $("bmDirectCategory").value = "SIGHTSEEING";
    if ($("bmDirectGroup")) $("bmDirectGroup").value = getActiveConcreteBmGroup();
    $("bmDirectAddress").value = "";
    $("bmDirectMemo").value = "";
    $("bmDirectLat").value = "";
    $("bmDirectLng").value = "";
    $("bmDirectAddBtn").textContent = "북마크 저장";
    $("bmCancelEditBtn").classList.add("hidden");
  }

  async function upsertBookmarkItem(item) {
    const cleanName = (item.name || "").trim();
    if (!cleanName) return;
    const normalized = {
      ...item,
      name: cleanName,
      groupName: (item.groupName || "").trim(),
      address: (item.address || "").trim(),
      memo: (item.memo || "").trim(),
    };
    const displacedIds = bookmarks
      .filter((b) =>
        b.id !== normalized.id &&
        (b.name || "").toLowerCase() === cleanName.toLowerCase() &&
        (b.address || "") === normalized.address
      )
      .map((b) => b.id);

    bookmarks = bookmarks.filter((b) => b.id !== normalized.id && !displacedIds.includes(b.id));
    bookmarks.unshift(normalized);

    syncMeta.bookmarksPendingUpload = true;
    syncMeta.pendingUpsertBookmarkIds = Array.from(
      new Set([...syncMeta.pendingUpsertBookmarkIds.filter((id) => !displacedIds.includes(id)), normalized.id])
    );
    syncMeta.pendingDeleteBookmarkIds = Array.from(
      new Set([...syncMeta.pendingDeleteBookmarkIds.filter((id) => id !== normalized.id), ...displacedIds])
    );
    persistSyncMeta();
    persistCachedBookmarks();
    updateBookmarkModalHeader();
    renderBookmarkList();

    try {
      await pushBookmarksToRemote();
    } catch (err) {
      toast(`북마크 원격 동기화 실패 (다음 동기화 시 재시도): ${err.message}`);
    }
  }

  async function deleteBookmarkItem(bm) {
    if (!confirm(`'${bm.name}'을(를) 북마크에서 삭제할까요?`)) return;
    bookmarks = bookmarks.filter((x) => x.id !== bm.id);
    syncMeta.bookmarksPendingUpload = true;
    syncMeta.pendingDeleteBookmarkIds = Array.from(new Set([...syncMeta.pendingDeleteBookmarkIds, bm.id]));
    syncMeta.pendingUpsertBookmarkIds = syncMeta.pendingUpsertBookmarkIds.filter((id) => id !== bm.id);
    persistSyncMeta();
    persistCachedBookmarks();

    if (editingBookmarkId === bm.id) resetBookmarkForm();
    updateBookmarkModalHeader();
    renderBookmarkList();

    try {
      await pushBookmarksToRemote();
      toast(`'${bm.name}' 북마크가 삭제되었습니다.`);
    } catch (err) {
      toast(`북마크 삭제 원격 반영 실패 (다음 동기화 시 재시도): ${err.message}`);
    }
  }

  function openBookmarkModal(pickMode = false) {
    bookmarkPickMode = pickMode;
    selectedBmGroup = "__ALL__";
    selectedBmCategory = "ALL";
    resetBookmarkForm();
    updateBookmarkModalHeader();
    $("bmSearchInput").value = "";
    const addSec = $("bmAddSection");
    if (addSec) addSec.classList.toggle("hidden", pickMode);
    if ($("bmPlaceSearchResults")) $("bmPlaceSearchResults").classList.add("hidden");
    renderBookmarkList();
    $("bookmarkModal").classList.remove("hidden");
  }

  function renderBookmarkFilterBars() {
    refreshBookmarkGroupSuggestions();
    const groups = getExistingBookmarkGroups();
    if (selectedBmGroup !== "__ALL__" && selectedBmGroup !== "__UNGROUPED__" && !groups.includes(selectedBmGroup)) {
      selectedBmGroup = "__ALL__";
    }

    const groupBar = $("bmGroupFilterBar");
    if (groupBar) {
      groupBar.innerHTML = "";
      const ungroupedCount = bookmarks.filter((b) => !(b.groupName || "").trim()).length;

      const addGroupChip = (value, label) => {
        const btn = document.createElement("button");
        btn.type = "button";
        btn.className = "bm-chip" + (selectedBmGroup === value ? " active" : "");
        btn.textContent = label;
        btn.onclick = () => {
          selectedBmGroup = value;
          if (!editingBookmarkId && $("bmDirectGroup")) {
            $("bmDirectGroup").value = getActiveConcreteBmGroup();
          }
          renderBookmarkList();
        };
        groupBar.appendChild(btn);
      };

      addGroupChip("__ALL__", `전체 (${bookmarks.length})`);
      for (const g of groups) {
        const cnt = bookmarks.filter((b) => (b.groupName || "").trim() === g).length;
        addGroupChip(g, `📁 ${g} (${cnt})`);
      }
      if (ungroupedCount > 0 && groups.length > 0) {
        addGroupChip("__UNGROUPED__", `미분류 (${ungroupedCount})`);
      }

      if (!bookmarkPickMode && getActiveConcreteBmGroup()) {
        const activeGroup = getActiveConcreteBmGroup();
        const renameBtn = document.createElement("button");
        renameBtn.type = "button";
        renameBtn.className = "bm-chip-action";
        renameBtn.textContent = "✏️ 이름 변경";
        renameBtn.title = "선택한 북마크 카테고리 이름 변경 또는 해제";
        renameBtn.onclick = () => {
          const next = prompt(`'${activeGroup}' 카테고리의 새 이름을 입력하세요.\n(빈 값으로 확인하면 카테고리가 해제됩니다)`, activeGroup);
          if (next === null) return;
          renameBookmarkGroup(activeGroup, next);
        };
        groupBar.appendChild(renameBtn);
      }
    }

    const catBar = $("bmCatFilterBar");
    if (catBar) {
      catBar.innerHTML = "";
      const entries = [["ALL", "전체 유형"], ...Object.entries(CATEGORY_LABELS)];
      for (const [key, label] of entries) {
        const btn = document.createElement("button");
        btn.type = "button";
        btn.className = "bm-chip" + (selectedBmCategory === key ? " active" : "");
        btn.textContent = label;
        btn.onclick = () => {
          selectedBmCategory = key;
          renderBookmarkList();
        };
        catBar.appendChild(btn);
      }
    }
  }

  function renderBookmarkList() {
    renderBookmarkFilterBars();
    const q = $("bmSearchInput").value.trim().toLowerCase();
    const el = $("bmListContainer");
    el.innerHTML = "";
    const filtered = bookmarks.filter((b) => {
      const grp = (b.groupName || "").trim();
      const matchGroup = selectedBmGroup === "__ALL__"
        ? true
        : selectedBmGroup === "__UNGROUPED__"
          ? grp === ""
          : grp === selectedBmGroup;
      const matchCat = selectedBmCategory === "ALL" || (b.category || "SIGHTSEEING") === selectedBmCategory;
      const matchQuery = !q ||
        (b.name || "").toLowerCase().includes(q) ||
        grp.toLowerCase().includes(q) ||
        (b.address || "").toLowerCase().includes(q) ||
        (b.memo || "").toLowerCase().includes(q);
      return matchGroup && matchCat && matchQuery;
    });
    if (!filtered.length) {
      el.innerHTML = `<div class="search-result-item muted">조건에 맞는 장소 북마크가 없습니다.</div>`;
      return;
    }
    const activeTrip = currentTrip();
    for (const bm of filtered) {
      const row = document.createElement("div");
      row.className = "search-result-item";
      row.style.display = "flex";
      row.style.justifyContent = "space-between";
      row.style.alignItems = "center";
      row.style.gap = "8px";
      const grp = (bm.groupName || "").trim();
      const groupBadge = grp ? `<span class="bm-group-badge">📁 ${escapeHtml(grp)}</span>` : "";
      row.innerHTML = `
        <div style="flex:1;min-width:0;">
          <div>${groupBadge}<strong>${escapeHtml(bm.name)}</strong></div>
          <div class="small muted">${escapeHtml(CATEGORY_LABELS[bm.category] || "관광지")}${bm.address ? " · " + escapeHtml(bm.address) : ""}</div>
          ${bm.memo ? `<div class="small muted">${escapeHtml(bm.memo)}</div>` : ""}
        </div>
        <div style="display:flex;gap:4px;flex-shrink:0;">
          ${bookmarkPickMode
            ? `<button class="btn btn-sm btn-primary" data-pick>불러오기</button>`
            : `${activeTrip ? `<button class="btn btn-sm btn-primary" data-add-trip>일정 넣기</button>` : ""}<button class="btn btn-sm" data-map>구글맵</button><button class="btn btn-sm" data-edit>수정</button>`}
          <button class="btn btn-sm" data-del>삭제</button>
        </div>
      `;
      if (bookmarkPickMode) {
        row.querySelector("[data-pick]").onclick = () => {
          $("mSpotTitle").value = bm.name || "";
          $("mSpotCategory").value = bm.category || "SIGHTSEEING";
          $("mSpotAddress").value = bm.address || "";
          $("mSpotLat").value = bm.latitude ?? "";
          $("mSpotLng").value = bm.longitude ?? "";
          $("mSpotMemo").value = bm.memo || "";
          $("bookmarkModal").classList.add("hidden");
          toast(`'${bm.name}' 북마크를 불러왔습니다.`);
        };
      } else {
        const addBtn = row.querySelector("[data-add-trip]");
        if (addBtn && activeTrip) {
          addBtn.onclick = async () => {
            const targetDay = selectedDay > 0 ? selectedDay : 1;
            const newSpot = {
              id: uuid(),
              dayNumber: targetDay,
              orderIndex: spotsForDay(activeTrip, targetDay).length,
              title: bm.name,
              category: bm.category || "SIGHTSEEING",
              startTime: "10:00",
              durationMinutes: 60,
              address: bm.address || "",
              latitude: hasCoords(bm) ? bm.latitude : null,
              longitude: hasCoords(bm) ? bm.longitude : null,
              estimatedCostWon: 0,
              memo: bm.memo || "",
              imageUrl: bm.imageUrl || "",
              googleMapsUrl: bm.googleMapsUrl || "",
              isCompleted: false,
              nextTravelMode: "transit",
              memoImages: [],
            };
            activeTrip.spots = normalizeSpotOrder([...(activeTrip.spots || []), newSpot]);
            await saveTripAndSync(activeTrip);
            toast(`'${bm.name}'을(를) Day ${targetDay} 일정에 추가했습니다.`);
          };
        }
        row.querySelector("[data-map]").onclick = () => openSpotGoogleMaps({ title: bm.name, address: bm.address, latitude: bm.latitude, longitude: bm.longitude });
        row.querySelector("[data-edit]").onclick = () => {
          editingBookmarkId = bm.id;
          $("bmDirectName").value = bm.name || "";
          $("bmDirectCategory").value = bm.category || "SIGHTSEEING";
          if ($("bmDirectGroup")) $("bmDirectGroup").value = (bm.groupName || "").trim();
          $("bmDirectAddress").value = bm.address || "";
          $("bmDirectMemo").value = bm.memo || "";
          $("bmDirectLat").value = bm.latitude ?? "";
          $("bmDirectLng").value = bm.longitude ?? "";
          $("bmDirectAddBtn").textContent = "수정 저장";
          $("bmCancelEditBtn").classList.remove("hidden");
          $("bmDirectName").focus();
        };
      }
      row.querySelector("[data-del]").onclick = () => deleteBookmarkItem(bm);
      el.appendChild(row);
    }
  }

  function openPhoneModal() {
    if (!settings.token || !settings.repo) {
      toast("먼저 연결 설정에서 GitHub 토큰을 저장해 주세요.");
      openSettingsModal();
      return;
    }
    const payload = { repo: settings.repo, branch: settings.branch || "main", token: settings.token };
    const code = toBase64Url(JSON.stringify(payload));
    $("bookmarkUrlOutput").value = `${WEB_BASE_URL}#setup=${code}`;
    $("setupCodeOutput").value = `planlog://setup?data=${encodeURIComponent(code)}`;
    $("phoneModal").classList.remove("hidden");
  }

  function openSettingsModal() {
    $("cfgQuickCode").value = "";
    $("cfgRepo").value = settings.repo || DEFAULT_REPO;
    $("cfgBranch").value = settings.branch || DEFAULT_BRANCH;
    $("cfgDeviceName").value = settings.deviceName || "내 PC";
    $("cfgToken").value = settings.token || "";
    $("cfgStatus").textContent = "";
    $("settingsModal").classList.remove("hidden");
  }

  function escapeHtml(str) {
    return String(str || "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  // 테마 & 자동 동기화 설정 복원
  if (localStorage.getItem(THEME_KEY) === "dark") {
    document.body.classList.add("dark");
    $("themeBtn").textContent = "☀️";
  }
  const savedAutoSync = localStorage.getItem(AUTOSYNC_KEY);
  if (savedAutoSync !== null) {
    $("autoSyncCheckbox").checked = savedAutoSync === "true";
  }
  $("autoSyncCheckbox").onchange = () => {
    safeStorageSet(AUTOSYNC_KEY, String($("autoSyncCheckbox").checked));
  };

  // 이벤트 바인딩
  document.querySelectorAll("[data-close]").forEach((btn) => {
    btn.onclick = () => $(btn.getAttribute("data-close")).classList.add("hidden");
  });

  $("syncBtn").onclick = syncNow;
  $("newTripBtn").onclick = () => openTripModal(null);
  $("editTripBtn").onclick = () => openTripModal(currentTrip());
  $("printPdfBtn").onclick = printTripWithDayMaps;
  $("openDayGoogleRouteBtn").onclick = openDayRouteGoogleMaps;
  $("addSpotBtn").onclick = () => openSpotModal(null);
  $("bookmarksBtn").onclick = () => openBookmarkModal(false);
  $("loadBookmarkToSpotBtn").onclick = () => openBookmarkModal(true);
  $("pickSpotOnMapBtn").onclick = () => setMapPickMode(true);
  $("cancelMapPickBtn").onclick = () => {
    setMapPickMode(false);
    $("spotModal").classList.remove("hidden");
  };
  $("toggleMapBtn").onclick = () => {
    $("workspace").classList.toggle("mobile-map-open");
    scheduleMapInvalidate();
  };
  $("closeMobileMapBtn").onclick = () => {
    if (isPickingSpotLocation) {
      setMapPickMode(false);
      $("spotModal").classList.remove("hidden");
    } else {
      $("workspace").classList.remove("mobile-map-open");
    }
  };

  $("bmSearchInput").oninput = renderBookmarkList;
  $("bmCancelEditBtn").onclick = resetBookmarkForm;

  const runBmPlaceSearch = async () => {
    const q = $("bmPlaceSearchInput").value.trim();
    if (q.length < 2) return toast("검색어를 2글자 이상 입력해 주세요.");
    const resEl = $("bmPlaceSearchResults");
    resEl.innerHTML = `<div class="search-result-item">검색 중...</div>`;
    resEl.classList.remove("hidden");
    try {
      const resp = await fetch(`https://nominatim.openstreetmap.org/search?format=jsonv2&q=${encodeURIComponent(q)}&limit=5&accept-language=ko,en`);
      const items = await resp.json();
      resEl.innerHTML = "";
      if (!items.length) {
        resEl.innerHTML = `<div class="search-result-item muted">검색 결과가 없습니다.</div>`;
        return;
      }
      for (const item of items) {
        const div = document.createElement("div");
        div.className = "search-result-item";
        const name = item.name || item.display_name.split(",")[0];
        div.innerHTML = `<strong>+ ${escapeHtml(name)}</strong><div class="small muted">${escapeHtml(item.display_name)}</div>`;
        div.onclick = async () => {
          const grp = ($("bmDirectGroup")?.value || "").trim() || getActiveConcreteBmGroup();
          await upsertBookmarkItem({
            id: uuid(),
            name,
            category: $("bmDirectCategory")?.value || "SIGHTSEEING",
            groupName: grp,
            address: item.display_name || "",
            latitude: Number.isFinite(Number(item.lat)) ? Number(item.lat) : null,
            longitude: Number.isFinite(Number(item.lon)) ? Number(item.lon) : null,
            memo: "",
            imageUrl: "",
            googleMapsUrl: "",
            createdAtMs: Date.now(),
          });
          $("bmPlaceSearchInput").value = "";
          resEl.classList.add("hidden");
          toast(grp ? `'${name}' 북마크에 저장되었습니다. (${grp})` : `'${name}' 북마크에 저장되었습니다.`);
        };
        resEl.appendChild(div);
      }
    } catch (_) {
      resEl.innerHTML = `<div class="search-result-item muted">검색 실패</div>`;
    }
  };
  $("bmPlaceSearchBtn").onclick = runBmPlaceSearch;
  $("bmPlaceSearchInput").addEventListener("keydown", (e) => {
    if (e.key === "Enter") { e.preventDefault(); runBmPlaceSearch(); }
  });

  $("bmDirectAddBtn").onclick = async () => {
    const name = $("bmDirectName").value.trim();
    if (!name) return toast("장소명을 입력해 주세요.");
    const existing = editingBookmarkId ? bookmarks.find((b) => b.id === editingBookmarkId) : null;
    const rawLat = $("bmDirectLat").value.trim();
    const rawLng = $("bmDirectLng").value.trim();
    const lat = rawLat !== "" ? Number(rawLat) : null;
    const lng = rawLng !== "" ? Number(rawLng) : null;
    await upsertBookmarkItem({
      id: existing?.id || uuid(),
      name,
      category: $("bmDirectCategory").value || "SIGHTSEEING",
      groupName: ($("bmDirectGroup")?.value || "").trim(),
      address: $("bmDirectAddress").value.trim(),
      latitude: Number.isFinite(lat) ? lat : null,
      longitude: Number.isFinite(lng) ? lng : null,
      memo: $("bmDirectMemo").value.trim(),
      imageUrl: existing?.imageUrl || "",
      googleMapsUrl: existing?.googleMapsUrl || "",
      createdAtMs: existing?.createdAtMs || Date.now(),
    });
    const wasEdit = Boolean(existing);
    resetBookmarkForm();
    toast(wasEdit ? `'${name}' 북마크가 수정되었습니다.` : `'${name}' 북마크에 저장되었습니다.`);
  };

  $("mSpotMemoImgInput").onchange = async (e) => {
    const files = Array.from(e.target.files || []);
    const remain = Math.max(0, 6 - editingSpotMemoImages.length);
    for (const f of files.slice(0, remain)) {
      const url = await compressImageFileToDataUrl(f);
      if (url) editingSpotMemoImages.push(url);
    }
    renderSpotMemoImgPreview();
    e.target.value = "";
  };
  $("saveCurrentSpotBookmarkBtn").onclick = async () => {
    const name = $("mSpotTitle").value.trim();
    if (!name) return toast("먼저 장소명을 입력해 주세요.");
    const rawLat = $("mSpotLat").value.trim();
    const rawLng = $("mSpotLng").value.trim();
    const lat = rawLat !== "" ? Number(rawLat) : null;
    const lng = rawLng !== "" ? Number(rawLng) : null;
    const groupTag = (currentTrip()?.destination || "").trim();
    await upsertBookmarkItem({
      id: uuid(),
      name,
      category: $("mSpotCategory").value,
      groupName: groupTag,
      address: $("mSpotAddress").value.trim(),
      latitude: Number.isFinite(lat) ? lat : null,
      longitude: Number.isFinite(lng) ? lng : null,
      memo: $("mSpotMemo").value.trim(),
      imageUrl: "",
      googleMapsUrl: "",
      createdAtMs: Date.now(),
    });
    toast(groupTag ? `'${name}' 북마크에 따로 저장되었습니다. (${groupTag})` : `'${name}' 북마크에 따로 저장되었습니다.`);
  };
  $("phoneConnectBtn").onclick = openPhoneModal;
  $("settingsBtn").onclick = openSettingsModal;
  $("openSettingsFromNotice").onclick = openSettingsModal;
  $("tripSearchInput").oninput = renderTripList;

  $("themeBtn").onclick = () => {
    const isDark = document.body.classList.toggle("dark");
    $("themeBtn").textContent = isDark ? "☀️" : "🌙";
    safeStorageSet(THEME_KEY, isDark ? "dark" : "light");
  };

  document.querySelectorAll(".view-tab").forEach((tab) => {
    tab.onclick = () => {
      document.querySelectorAll(".view-tab").forEach((t) => t.classList.remove("active"));
      tab.classList.add("active");
      activeView = tab.dataset.view;
      renderTripDetail();
    };
  });

  $("deleteTripBtn").onclick = async () => {
    const trip = currentTrip();
    if (!trip || !confirm(`'${trip.title}' 여행을 삭제할까요?`)) return;
    trips = trips.filter((t) => t.id !== trip.id);
    selectedTripId = trips[0]?.id || null;
    syncMeta.pendingUploadIds = syncMeta.pendingUploadIds.filter((id) => id !== trip.id);
    syncMeta.pendingDeleteIds = Array.from(new Set([...syncMeta.pendingDeleteIds, trip.id]));
    persistSyncMeta();
    persistCachedTrips();
    renderAll();
    try {
      await deleteTripFromRemote(trip.id);
      toast(`'${trip.title}' 여행이 삭제되었습니다.`);
    } catch (err) {
      toast(`원격 삭제 실패 (다음 동기화 시 재시도): ${err.message}`);
    }
  };

  $("saveTripModalBtn").onclick = async () => {
    const dest = $("mTripDest").value.trim() || "여행지";
    const title = $("mTripTitle").value.trim() || `${dest} 여행`;
    const existing = editingTripId ? trips.find((t) => t.id === editingTripId) : null;
    const now = Date.now();
    const trip = existing ? { ...existing } : {
      id: uuid(),
      spots: [],
      checklist: [
        { id: uuid(), title: "신분증 / 운전면허증", category: "필수", isChecked: false },
        { id: uuid(), title: "보조배터리 & 충전 케이블", category: "전자기기", isChecked: false },
      ],
      createdAtMs: now,
    };
    const nextDayCount = Math.min(30, Math.max(1, Number($("mTripDays").value || 3)));
    trip.title = title;
    trip.destination = dest;
    trip.startDate = $("mTripStart").value || new Date().toISOString().slice(0, 10);
    trip.dayCount = nextDayCount;
    trip.travelerCount = Math.min(30, Math.max(1, Number($("mTripTravelers").value || 2)));
    trip.budgetWon = Math.max(0, Number($("mTripBudget").value || 0));
    trip.coverColorIndex = Number($("mTripColor").value || 0);
    trip.notes = $("mTripNotes").value.trim();
    trip.spots = clampSpotsToDayCount(trip.spots || [], nextDayCount);
    if (selectedDay > nextDayCount) selectedDay = nextDayCount;
    selectedTripId = trip.id;
    $("tripModal").classList.add("hidden");
    await saveTripAndSync(trip);
  };

  $("saveSpotModalBtn").onclick = async () => {
    const trip = currentTrip();
    if (!trip) return;
    const title = $("mSpotTitle").value.trim();
    if (!title) return toast("장소명을 입력해 주세요.");
    const dayNumber = Math.min(30, Math.max(1, Number($("mSpotDay").value || 1)));
    if (dayNumber > trip.dayCount) trip.dayCount = dayNumber;

    const existing = editingSpotId ? (trip.spots || []).find((s) => s.id === editingSpotId) : null;
    const rawLat = $("mSpotLat").value.trim();
    const rawLng = $("mSpotLng").value.trim();
    const lat = rawLat !== "" ? Number(rawLat) : null;
    const lng = rawLng !== "" ? Number(rawLng) : null;
    const durationVal = Math.min(720, Math.max(5, Number($("mSpotDuration").value || 60)));

    const movedToDifferentDay = existing && Number(existing.dayNumber) !== dayNumber;
    const targetOrderIndex = (!existing || movedToDifferentDay)
      ? ((trip.spots || []).filter((s) => s.dayNumber === dayNumber && s.id !== existing?.id).reduce((m, s) => Math.max(m, Number(s.orderIndex ?? -1)), -1) + 1)
      : existing.orderIndex;

    const spot = {
      id: existing?.id || uuid(),
      dayNumber,
      orderIndex: targetOrderIndex,
      title,
      category: $("mSpotCategory").value,
      startTime: $("mSpotTime").value || "10:00",
      durationMinutes: durationVal,
      address: $("mSpotAddress").value.trim(),
      latitude: Number.isFinite(lat) ? lat : null,
      longitude: Number.isFinite(lng) ? lng : null,
      estimatedCostWon: Math.max(0, Number($("mSpotCost").value || 0)),
      memo: $("mSpotMemo").value.trim(),
      imageUrl: existing?.imageUrl || "",
      googleMapsUrl: existing?.googleMapsUrl || "",
      isCompleted: existing?.isCompleted || false,
      nextTravelMode: existing?.nextTravelMode || "transit",
      memoImages: [...editingSpotMemoImages],
    };
    const nextSpots = existing
      ? (trip.spots || []).map((s) => (s.id === spot.id ? spot : s))
      : [...(trip.spots || []), spot];
    trip.spots = normalizeSpotOrder(nextSpots);

    selectedDay = dayNumber;
    $("spotModal").classList.add("hidden");
    await saveTripAndSync(trip);
  };

  const runSpotSearch = async () => {
    const q = $("mSpotSearch").value.trim();
    if (q.length < 2) return toast("검색어를 2글자 이상 입력해 주세요.");
    const resEl = $("spotSearchResults");
    resEl.innerHTML = `<div class="search-result-item">검색 중...</div>`;
    resEl.classList.remove("hidden");
    try {
      const resp = await fetch(`https://nominatim.openstreetmap.org/search?format=jsonv2&q=${encodeURIComponent(q)}&limit=6&accept-language=ko,en`);
      const items = await resp.json();
      resEl.innerHTML = "";
      if (!items.length) {
        resEl.innerHTML = `<div class="search-result-item muted">검색 결과가 없습니다.</div>`;
        return;
      }
      for (const item of items) {
        const div = document.createElement("div");
        div.className = "search-result-item";
        const name = item.name || item.display_name.split(",")[0];
        div.innerHTML = `<strong>${escapeHtml(name)}</strong><div class="small muted">${escapeHtml(item.display_name)}</div>`;
        div.onclick = () => {
          $("mSpotTitle").value = name;
          $("mSpotAddress").value = item.display_name;
          $("mSpotLat").value = Number(item.lat).toFixed(6);
          $("mSpotLng").value = Number(item.lon).toFixed(6);
          resEl.classList.add("hidden");
        };
        resEl.appendChild(div);
      }
    } catch (_) {
      resEl.innerHTML = `<div class="search-result-item muted">검색 실패</div>`;
    }
  };
  $("searchSpotBtn").onclick = runSpotSearch;
  $("mSpotSearch").addEventListener("keydown", (e) => {
    if (e.key === "Enter") { e.preventDefault(); runSpotSearch(); }
  });

  const runParseGmaps = () => {
    const raw = $("mSpotGmapsLink").value.trim();
    const m = raw.match(/!3d(-?\d+(?:\.\d+)?)!4d(-?\d+(?:\.\d+)?)/) ||
      raw.match(/[?&](?:q|query|ll|center)=(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)/) ||
      raw.match(/@(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)/);
    if (m) {
      $("mSpotLat").value = m[1];
      $("mSpotLng").value = m[2];
      toast("구글맵 링크에서 좌표를 추출했습니다.");
    } else {
      toast("좌표를 찾지 못했습니다. 전체 URL을 붙여넣어 주세요.");
    }
  };
  $("parseGmapsBtn").onclick = runParseGmaps;
  $("mSpotGmapsLink").addEventListener("keydown", (e) => {
    if (e.key === "Enter") { e.preventDefault(); runParseGmaps(); }
  });

  const runAddChecklist = async () => {
    const trip = currentTrip();
    const title = $("newChecklistInput").value.trim();
    if (!trip || !title) return;
    trip.checklist = [...(trip.checklist || []), { id: uuid(), title, category: "일반", isChecked: false }];
    $("newChecklistInput").value = "";
    await saveTripAndSync(trip);
  };
  $("addChecklistBtn").onclick = runAddChecklist;
  $("newChecklistInput").addEventListener("keydown", (e) => {
    if (e.key === "Enter") { e.preventDefault(); runAddChecklist(); }
  });

  $("addDefaultChecklistBtn").onclick = async () => {
    const trip = currentTrip();
    if (!trip) return;
    const defaults = ["신분증 / 운전면허증", "보조배터리 & 충전 케이블", "선크림 & 선글라스", "상비약 & 밴드", "숙소 예약 확인증"];
    const existing = new Set((trip.checklist || []).map((c) => c.title));
    for (const d of defaults) {
      if (!existing.has(d)) trip.checklist.push({ id: uuid(), title: d, category: "필수", isChecked: false });
    }
    await saveTripAndSync(trip);
  };

  $("applyQuickCodeBtn").onclick = () => {
    const parsed = decodeSetupCode($("cfgQuickCode").value);
    if (!parsed) return toast("유효한 연결 코드가 아닙니다.");
    $("cfgRepo").value = parsed.repo;
    $("cfgBranch").value = parsed.branch;
    $("cfgToken").value = parsed.token;
    $("cfgStatus").textContent = "연결 코드가 입력되었습니다. [저장 및 동기화]를 눌러주세요.";
  };

  $("testConnBtn").onclick = async () => {
    const repo = $("cfgRepo").value.trim();
    const tok = $("cfgToken").value.trim();
    if (!repo || !tok) return toast("저장소와 토큰을 입력해 주세요.");
    try {
      const r = await fetch(`https://api.github.com/repos/${repo}`, {
        headers: { Authorization: `Bearer ${tok}`, Accept: "application/vnd.github+json" },
      });
      if (!r.ok) throw new Error(`HTTP ${r.status}`);
      const info = await r.json();
      $("cfgStatus").textContent = `연결 성공! (${info.full_name} · ${info.private ? "비공개" : "공개"})`;
    } catch (e) {
      $("cfgStatus").textContent = `연결 실패: ${e.message}`;
    }
  };

  $("createRepoBtn").onclick = async () => {
    const repoName = ($("cfgRepo").value.trim() || DEFAULT_REPO).split("/").pop();
    const tok = $("cfgToken").value.trim();
    if (!tok) return toast("먼저 GitHub 토큰을 입력해 주세요.");
    try {
      const r = await fetch("https://api.github.com/user/repos", {
        method: "POST",
        headers: { Authorization: `Bearer ${tok}`, Accept: "application/vnd.github+json", "Content-Type": "application/json" },
        body: JSON.stringify({ name: repoName, description: "PlanLog private trip sync repository", private: true, auto_init: true }),
      });
      if (!r.ok) throw new Error(`HTTP ${r.status}`);
      const info = await r.json();
      $("cfgRepo").value = info.full_name;
      $("cfgBranch").value = info.default_branch || "main";
      $("cfgStatus").textContent = `비공개 저장소 생성 완료: ${info.full_name}`;
    } catch (e) {
      $("cfgStatus").textContent = `생성 실패: ${e.message}`;
    }
  };

  $("saveSettingsBtn").onclick = () => {
    saveSettings({
      repo: $("cfgRepo").value.trim() || DEFAULT_REPO,
      branch: $("cfgBranch").value.trim() || DEFAULT_BRANCH,
      deviceName: $("cfgDeviceName").value.trim() || "내 PC",
      token: $("cfgToken").value.trim(),
    });
    $("settingsModal").classList.add("hidden");
    syncNow();
  };

  $("copyBookmarkUrlBtn").onclick = () => {
    navigator.clipboard?.writeText($("bookmarkUrlOutput").value);
    toast("원클릭 북마크 URL을 복사했습니다.");
  };
  $("copySetupCodeBtn").onclick = () => {
    navigator.clipboard?.writeText($("setupCodeOutput").value);
    toast("폰 연결 코드를 복사했습니다.");
  };

  // 자동 동기화 (30초 + 포커스 복귀)
  setInterval(() => {
    if ($("autoSyncCheckbox").checked && !document.hidden) syncNow();
  }, 30000);
  window.addEventListener("focus", () => {
    if ($("autoSyncCheckbox").checked) syncNow();
  });

  // 패널 경계선 드래그 조절 및 크기 저장
  let currentPaneWidths = loadPaneWidths();
  let mapResizeRaf = 0;

  function loadPaneWidths() {
    try {
      const parsed = JSON.parse(localStorage.getItem(PANE_WIDTHS_KEY) || "{}");
      const sidebar = Number(parsed?.sidebar);
      const map = Number(parsed?.map);
      return {
        sidebar: Number.isFinite(sidebar) && sidebar >= MIN_SIDEBAR_WIDTH ? sidebar : DEFAULT_SIDEBAR_WIDTH,
        map: Number.isFinite(map) && map >= MIN_MAP_WIDTH ? map : DEFAULT_MAP_WIDTH,
      };
    } catch (_) {
      return { sidebar: DEFAULT_SIDEBAR_WIDTH, map: DEFAULT_MAP_WIDTH };
    }
  }

  function savePaneWidths(sidebar, map) {
    try {
      localStorage.setItem(PANE_WIDTHS_KEY, JSON.stringify({
        sidebar: Math.round(sidebar),
        map: Math.round(map),
      }));
    } catch (_) {}
  }

  function scheduleMapInvalidate() {
    if (mapResizeRaf) cancelAnimationFrame(mapResizeRaf);
    mapResizeRaf = requestAnimationFrame(() => {
      mapResizeRaf = 0;
      if (mapInstance) mapInstance.invalidateSize({ animate: false });
    });
  }

  function applyPaneWidths(sidebarW, mapW, persist = false) {
    const workspace = $("workspace");
    if (!workspace) return;
    const totalW = workspace.clientWidth;
    let clampedSidebar = Math.max(MIN_SIDEBAR_WIDTH, sidebarW);
    let clampedMap = Math.max(MIN_MAP_WIDTH, mapW);

    if (totalW > 0) {
      if (window.innerWidth <= 1080) {
        const maxSidebar = Math.max(MIN_SIDEBAR_WIDTH, totalW - 260 - RESIZER_SIZE);
        clampedSidebar = Math.min(clampedSidebar, maxSidebar);
      } else {
        const maxSidebar = Math.max(
          MIN_SIDEBAR_WIDTH,
          totalW - MIN_CENTER_WIDTH - MIN_MAP_WIDTH - RESIZER_SIZE * 2
        );
        clampedSidebar = Math.min(clampedSidebar, maxSidebar);
        const maxMap = Math.max(
          MIN_MAP_WIDTH,
          totalW - MIN_CENTER_WIDTH - clampedSidebar - RESIZER_SIZE * 2
        );
        clampedMap = Math.min(clampedMap, maxMap);
      }
    }

    const finalSidebar = Math.round(clampedSidebar);
    const finalMap = Math.round(clampedMap);
    workspace.style.setProperty("--sidebar-width", `${finalSidebar}px`);
    workspace.style.setProperty("--map-width", `${finalMap}px`);
    currentPaneWidths = { sidebar: finalSidebar, map: finalMap };
    if (persist) savePaneWidths(finalSidebar, finalMap);
    scheduleMapInvalidate();
  }

  function bindResizer(handleEl, side) {
    if (!handleEl) return;
    handleEl.addEventListener("pointerdown", (e) => {
      if (e.button !== undefined && e.button !== 0) return;
      e.preventDefault();
      const workspace = $("workspace");
      const totalW = workspace ? workspace.clientWidth : 0;
      const startX = e.clientX;
      const startSidebar = currentPaneWidths.sidebar;
      const startMap = currentPaneWidths.map;

      handleEl.setPointerCapture?.(e.pointerId);
      handleEl.classList.add("dragging");
      document.body.classList.add("resizing-panes");

      const onPointerMove = (ev) => {
        const dx = ev.clientX - startX;
        if (side === "left") {
          let nextSidebar = startSidebar + dx;
          if (totalW > 0 && window.innerWidth > 1080) {
            const maxLeft = Math.max(
              MIN_SIDEBAR_WIDTH,
              totalW - MIN_CENTER_WIDTH - startMap - RESIZER_SIZE * 2
            );
            nextSidebar = Math.min(nextSidebar, maxLeft);
          }
          applyPaneWidths(nextSidebar, startMap, false);
        } else {
          applyPaneWidths(startSidebar, startMap - dx, false);
        }
      };

      const onPointerUp = (ev) => {
        window.removeEventListener("pointermove", onPointerMove);
        window.removeEventListener("pointerup", onPointerUp);
        window.removeEventListener("pointercancel", onPointerUp);
        handleEl.releasePointerCapture?.(ev.pointerId);
        handleEl.classList.remove("dragging");
        document.body.classList.remove("resizing-panes");
        savePaneWidths(currentPaneWidths.sidebar, currentPaneWidths.map);
        if (mapInstance) mapInstance.invalidateSize({ animate: false });
      };

      window.addEventListener("pointermove", onPointerMove);
      window.addEventListener("pointerup", onPointerUp);
      window.addEventListener("pointercancel", onPointerUp);
    });

    handleEl.addEventListener("dblclick", () => {
      if (side === "left") {
        applyPaneWidths(DEFAULT_SIDEBAR_WIDTH, currentPaneWidths.map, true);
        toast("여행 목록 너비를 기본 크기로 되돌렸습니다.");
      } else {
        applyPaneWidths(currentPaneWidths.sidebar, DEFAULT_MAP_WIDTH, true);
        toast("지도 너비를 기본 크기로 되돌렸습니다.");
      }
    });
  }

  function initPaneResizers() {
    applyPaneWidths(currentPaneWidths.sidebar, currentPaneWidths.map, false);
    bindResizer($("resizerLeft"), "left");
    bindResizer($("resizerRight"), "right");
    window.addEventListener("resize", () => {
      applyPaneWidths(currentPaneWidths.sidebar, currentPaneWidths.map, false);
    });
  }

  initPaneResizers();
  renderAll();
  syncNow();
})();
