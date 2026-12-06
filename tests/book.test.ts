import test from "node:test";
import assert from "node:assert/strict";
import { A, C } from "../src/utils/engine";
import {
  loadBook,
  importBook,
  replaceBook,
  saveBook,
  csvCell,
  BOOK_KEY,
  RECOVERY_KEY,
  bookRevision, inspectBackup, encryptedDesktopArchive,
} from "../src/utils/book";
class Memory {
  data = new Map<string, string>();
  getItem(k: string) {
    return this.data.get(k) ?? null;
  }
  setItem(k: string, v: string) {
    this.data.set(k, v);
  }
}
const legacy = () => ({
  fq: 300,
  fa: 5000,
  fexpiry: "2026-12-31",
  p1q: 150,
  p1a: 50,
  p1strike: 4500,
  p1expiry: "2026-11-26",
  p2q: 150,
  p2a: 70,
  p2strike: 4600,
  p2expiry: "2026-12-31",
  lot: 150,
  realized: -7000,
  costs: 50,
});
const valuationTime = Date.parse("2026-10-17T04:03:00Z");
const leg = () => ({
  type: "FUT",
  expiry: "2026-12-31",
  lots: 1,
  lotSize: 150,
  entry: 5000,
  manual: null,
});
test("first run is empty; corrupt storage is retained and never becomes template holdings", () => {
  const s = new Memory();
  assert.deepEqual(loadBook(s as any).book.legs, []);
  s.setItem("halpos3", "broken");
  const result = loadBook(s as any);
  assert.ok(result.blocked);
  assert.deepEqual(result.book.legs, []);
  assert.equal(s.getItem("halpos3"), "broken");
});
test("legacy book preserves quantities, manual marks, notes, journal and opening reconciliation", () => {
  const p = { ...legacy(), p1mark: 0, p1markAt: "2026-10-17T00:00:00Z" };
  const b = importBook({
    position: p,
    journal: [
      { date: "2026-10-16", kind: "fee", amount: 50, note: "already included" },
    ],
    notes: [{ title: "Thesis", text: "note", date: "2026-10-17" }],
  });
  assert.equal(b.legs.length, 3);
  assert.equal(b.legs[1].manual, 0);
  assert.equal(b.legacy.journal.length, 1);
  assert.equal(A.ledger(b, null).realized, -7000);
  assert.equal(A.ledger(b, null).charges, 50);
  assert.equal(b.notes[0].text, "note");
});
test("Android v2 backups keep every leg and settings through persistence", () => {
  const s = new Memory(),
    b = A.emptyBook();
  b.legs = Array.from({ length: 12 }, leg);
  b.notes = [{ title: "HAL", date: "2026-10-16", text: "saved" }];
  b.preferences.theme = "light";
  b.hedge.budget = 10000;
  replaceBook(s as any, A.emptyBook(), { book: b });
  const loaded = loadBook(s as any).book;
  assert.equal(loaded.legs.length, 12);
  assert.equal(loaded.hedge.budget, 10000);
  assert.equal(loaded.preferences.theme, "light");
  assert.equal(loaded.notes[0].text, "saved");
});
test("invalid import changes neither book nor recovery copy", () => {
  const s = new Memory(),
    b = A.emptyBook();
  b.legs = [leg()];
  saveBook(s as any, b);
  s.setItem(RECOVERY_KEY, "existing-recovery");
  const before = s.getItem(BOOK_KEY);
  assert.throws(
    () => replaceBook(s as any, b, { position: { ...legacy(), fq: 151 } }),
    /whole/,
  );
  assert.equal(s.getItem(BOOK_KEY), before);
  assert.equal(s.getItem(RECOVERY_KEY), "existing-recovery");
});
test("full backup round-trip retains journal and bookmarks and strips credentials", () => {
  const b = A.emptyBook();
  b.journal = [
    { id: "fee", date: "2026-10-17", kind: "fee", amount: 30, note: "fees" },
  ];
  b.bookmarks = [
    { title: "Filing", url: "https://www.nseindia.com/filing", source: "NSE" },
  ];
  const clean = importBook({ book: { ...b, token: "secret" } });
  assert.equal(clean.journal[0].amount, 30);
  assert.equal(clean.bookmarks.length, 1);
  assert.equal(clean.token, undefined);
});
test("CSV handles commas, quotes, newlines and spreadsheet formulas", () => {
  assert.equal(csvCell('a,"b"\nc'), '"a,""b""\nc"');
  assert.equal(csvCell("=1+1"), '"\'=1+1"');
});
test("put bid preference does not change futures LTP or quantities", () => {
  const l = leg(),
    s = {
      futures: [
        {
          expiry: l.expiry,
          lot_size: 150,
          quote: {
            last_price: 5100,
            bid: 5090,
            quote_as_of: "2026-10-17T04:00:00Z",
            last_trade_at: "2026-10-17T04:00:00Z",
          },
        },
      ],
    };
  assert.equal(C.mtm([l], s, valuationTime).total, 15000);
  assert.equal(C.mtm([l], { ...s, markMode: "bid" }, valuationTime).total, 15000);
  assert.equal(l.entry, 5000);
});
test("legacy realized totals survive subsequent actual close without double-counting settlements", () => {
  const b = importBook({ position: legacy() });
  const closed = A.closeLeg(b, 0, 1, 5100, 10, "2026-10-17");
  closed.journal.push({ kind: "settlement", date: "2026-10-17", amount: 8000 });
  const ledger = A.ledger(closed, null);
  assert.equal(ledger.realized, 8000);
  assert.equal(ledger.charges, 60);
  assert.equal(ledger.settlements, 8000);
});

test("full option quotes retain their own provider price and timestamp", () => {
  const l = {
    type: "PE",
    expiry: "2026-12-31",
    lots: 1,
    lotSize: 150,
    entry: 50,
    strike: 4900,
    manual: null,
  };
  const s = {
    option_expiry: l.expiry,
    fetched_at_iso: "2026-10-17T04:03:00Z",
    option_rows: [
      {
        strike: 4900,
        put: {
          lot_size: 150,
          ltp: 90,
          bid: 89,
          quote: {
            last_price: 100,
            bid: 99,
            quote_as_of: "2026-10-17T04:01:00Z",
            last_trade_at: "2026-10-17T04:01:00Z",
          },
        },
      },
    ],
  };
  const result = C.mark(l, s, valuationTime);
  assert.equal(result.price, 100);
  assert.equal(result.stamp, "2026-10-17T04:01:00Z");
  assert.equal(C.mark(l, { ...s, markMode: "bid" }, valuationTime).price, 99);
});

test("option marks never substitute retrieval time for an unknown provider time", () => {
  const l = { ...leg(), type: "PE", strike: 4900 };
  for (const quote of [undefined, null, { last_price: 100, bid: 99 }]) {
    const chain = {
      option_expiry: l.expiry,
      fetched_at_iso: "2026-10-17T04:03:00Z",
      quotes_fetched_at: "2026-10-17T04:03:00Z",
      option_rows: [
        { strike: l.strike, put: { lot_size: 150, ltp: 90, bid: 89, quote } },
      ],
    };
    for (const snapshot of [chain, { chains: { [l.expiry]: chain } }]) {
      const result = C.mark(l, snapshot, valuationTime);
      assert.equal(result.price, null);
      assert.equal(result.stamp, null);
      const bid = C.mark(l, { ...snapshot, markMode: "bid" }, valuationTime);
      assert.equal(bid.price, null);
      assert.equal(bid.stamp, null);
    }
  }
});

test("stale browser revisions block ordinary writes and destructive imports",()=>{
  const s=new Memory() as any,b=A.emptyBook();
  saveBook(s,b);const rev=bookRevision(s);
  const newer={...b,notes:[{id:"n",title:"Newer",text:"Keep this",date:"2026-12-04"}]};
  saveBook(s,newer,rev);const raw=s.getItem(BOOK_KEY);
  assert.throws(()=>saveBook(s,b,rev),/another tab/);
  assert.throws(()=>replaceBook(s,b,b,rev),/another tab/);
  assert.equal(s.getItem(BOOK_KEY),raw);assert.equal(s.getItem(RECOVERY_KEY),null);
});
test("encrypted desktop backup authenticates and preserves historical charges",async()=>{
  const b=A.emptyBook();
  b.journal=[{id:"fee",kind:"fee",date:"2026-12-04",amount:25}];
  const envelope=await encryptedDesktopArchive(b,"strong-test-password");
  assert.equal(envelope.format,"HAL Atlas encrypted book");
  assert.ok(!JSON.stringify(envelope).includes("2026-12-04"));
  const result=await inspectBackup(envelope,"strong-test-password");
  assert.equal(result.kind,"desktop");
  if(result.kind==="desktop")assert.equal(result.book.journal[0].amount,25);
  await assert.rejects(inspectBackup(envelope,"incorrect-password"),/Unlock failed/);
});
test("Android schema 4 review does not downgrade history or funding cash",async()=>{
  const b={version:4,legs:[],journal:[{id:"cash",kind:"funding",date:"2026-12-04",amount:10000}],legacy:{realized:-43900,costs:50,journal:[]}};
  const result=await inspectBackup({schema:4,book:b});
  assert.equal(result.kind,"android");
  if(result.kind==="android"){assert.equal(result.net,-43950);assert.equal(result.journal,1);}
  assert.throws(()=>importBook(b),/read-only/);
  await assert.rejects(inspectBackup({format:"HAL Atlas encrypted Room archive",version:1}),/Android Atlas/);
});

test("Android all-side schema 4 archive retains signed closed P&L in read-only review",async()=>{
 const leg={id:"short",type:"CE",side:"SELL",expiry:"2026-12-29",strike:4500,lots:1,lotSize:150,entry:60};
 const doc={version:4,legs:[leg],journal:[{id:"close-short",kind:"close",date:"2026-12-04",leg,exit:20,fees:25}]};
 const result=await inspectBackup({schema:4,book:doc});
 assert.equal(result.kind,"android");
 if(result.kind==="android"){assert.equal(result.realized,6000);assert.equal(result.net,5975);assert.equal(result.signedPositions,true);}
 assert.throws(()=>importBook(doc),/read-only/);
});

test("desktop CSV shares Android formula protection and preserves numeric negative values",()=>{
  assert.equal(csvCell(-3), '"-3"');
  assert.equal(csvCell("  =1+1"), "\"'  =1+1\"");
  assert.equal(csvCell("\tvalue"), "\"'\tvalue\"");
});
