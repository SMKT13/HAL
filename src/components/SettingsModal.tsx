import React, { useState, useRef } from "react";
import { viewerKey, setViewerKey } from "../utils/api";
import { importBook, inspectBackup, encryptedDesktopArchive, desktopArchive, bookRevision, download, RECOVERY_KEY } from "../utils/book";
import { Notice, Field } from "./UI";
import { SignedExpiryReview } from "./SignedExpiryReview";
export function SettingsModal({
  book,
  updateBook,
  onImport,
  onConnect,
  onClose,
}: any) {
  const [key, setKey] = useState(viewerKey()),
    [message, setMessage] = useState(""),
    [pending, setPending] = useState<any>(null);
  const [password,setPassword]=useState(""),[repeat,setRepeat]=useState("");
  const [androidReview,setAndroidReview]=useState<any>(null);
  const [encrypting,setEncrypting]=useState(false);
  const previewSerial=useRef(0);
  const preview = async (file?: File) => {
    if (!file) return;
    const serial=++previewSerial.current,revision=bookRevision(localStorage),secret=password;
    setPending(null);setAndroidReview(null);setPassword("");setRepeat("");
    try {
      if (file.size > 2000000) throw Error("Backup exceeds 2 MB.");
      const result=await inspectBackup(JSON.parse(await file.text()),secret);
      if(serial!==previewSerial.current)return;
      if(revision!==bookRevision(localStorage))throw Error("Book changed while opening the archive.");
      if(result.kind==="android"){
        setAndroidReview(result);
        setMessage("Android book reviewed without replacing or converting your desktop records.");
      }else{
        setPending({book:result.book,revision});
        setMessage("Backup validated. Review the counts before replacing the local book.");
      }
    } catch (e: any) {
      if(serial!==previewSerial.current)return;
      setPending(null);
      setMessage("Import rejected: " + e.message);
    }
  };
  const encrypt=async()=>{
    if(encrypting)return;
    const secret=password;
    if(secret.length<10||secret!==repeat){setMessage("Use at least ten characters and matching passwords.");return;}
    setPassword("");setRepeat("");setEncrypting(true);
    try{
      const envelope=await encryptedDesktopArchive(book,secret);
      download("hal-desk-encrypted.json",envelope);
      setMessage("Encrypted backup created. Keep your password separately.");
    }catch(e:any){setMessage(e.message);}
    finally{setEncrypting(false);}
  };
  return (
    <div className="modal-backdrop" onClick={onClose}>
      <section
        role="dialog"
        aria-modal="true"
        aria-label="Desk settings"
        className="modal panel"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="panel-head">
          <h2>Desk settings & backup</h2>
          <button onClick={onClose}>Close</button>
        </div>
        <h3>Connection</h3>
        <p className="muted small">
          Use the server’s HAL viewer key. Upstox and Gemini keys stay on the
          server. The viewer key is kept in memory for this tab only, clears on
          refresh, and is excluded from backups.
        </p>
        <Field label="Viewer key">
          <input
            type="password"
            autoComplete="off"
            value={key}
            onChange={(e) => setKey(e.target.value)}
          />
        </Field>
        <button
          className="primary"
          onClick={() => {
            setViewerKey(key);
            onConnect();
          }}
        >
          Connect & refresh
        </button>
        <h3>Appearance & refresh</h3>
        <div className="form-grid">
          <Field label="Theme">
            <select
              aria-label="Theme"
              value={book.preferences.theme}
              onChange={(e) =>
                updateBook({
                  ...book,
                  preferences: { ...book.preferences, theme: e.target.value },
                })
              }
            >
              <option value="dark">Midnight</option>
              <option value="light">Light</option>
              <option value="system">System</option>
            </select>
          </Field>
          <label className="consent">
            <input
              type="checkbox"
              checked={book.preferences.auto}
              onChange={(e) =>
                updateBook({
                  ...book,
                  preferences: { ...book.preferences, auto: e.target.checked },
                })
              }
            />
            Refresh every minute while visible
          </label>
        </div>
        <h3>Local book & backups</h3>
        <p className="muted small">
          Positions, journal, notes, bookmarks, hedge settings and preferences
          stay in this browser. They are shared with Gemini only when you
          explicitly run an AI request. Browser storage can be cleared; export a
          backup regularly.
        </p>
        <Field label="Backup password (enter before selecting an encrypted file)">
          <input type="password" autoComplete="off" value={password} onChange={e=>setPassword(e.target.value)}/>
        </Field>
        <Field label="Confirm password for encrypted export">
          <input type="password" autoComplete="new-password" value={repeat} onChange={e=>setRepeat(e.target.value)}/>
        </Field>
        <div className="actions">
          <button onClick={encrypt} disabled={encrypting}>Export encrypted backup</button>
          <button onClick={() => {
            if(window.confirm("Export unencrypted financial records? Anyone with the file can read them."))
              download("hal-desk-backup.json",desktopArchive(book));
          }}>Export plaintext backup</button>
          <label className="button">
            Import backup
            <input
              aria-label="Import backup"
              type="file"
              accept=".json,application/json"
              onChange={(e) => {
                preview(e.target.files?.[0]);
                e.target.value = "";
              }}
            />
          </label>
          <button
            onClick={() => {
              try {
                const raw = localStorage.getItem(RECOVERY_KEY);
                if (!raw) throw Error("No recovery copy available.");
                ++previewSerial.current;setAndroidReview(null);
                setPending({book:importBook(JSON.parse(raw)),revision:bookRevision(localStorage)});
                setMessage("Recovery copy loaded for review.");
              } catch (e: any) {
                setMessage(e.message);
              }
            }}
          >
            Review recovery copy
          </button>
        </div>
        <Notice>{message}</Notice>
        {androidReview&&<div className="import-review">
          <h3>Android archive · read-only</h3>
          <p>{androidReview.legs} open legs · {androidReview.journal} journal entries · {androidReview.history} historical records</p>
          <p>Realised gross ₹{androidReview.realized} · charges ₹{androidReview.charges} · booked net ₹{androidReview.net}</p>
          {androidReview.signedPositions&&<p>Includes short positions or calls. Signed accounting reviewed; expiry risk is conditional, editing remains disabled.</p>}
          <SignedExpiryReview groups={androidReview.expiryGroups}/>
          <p>Restore the original archive in Android Atlas. Desktop cannot safely edit all schema 4 records.</p>
          <button onClick={()=>setAndroidReview(null)}>Close review</button>
        </div>}
        {pending && (
          <div className="import-review">
            <h3>Review replacement</h3>
            <p>
              {pending.book.legs.length} open legs · {pending.book.journal.length} journal
              entries · {pending.book.notes.length} notes ·{" "}
              {pending.book.bookmarks.length} bookmarks
              {pending.book.legacy ? " · Legacy reconciliation retained" : ""}
            </p>
            <p className="muted small">
              The current saved book will be retained as a recovery copy.
            </p>
            <button
              className="primary"
              onClick={() => {
                try {
                  onImport(pending.book,pending.revision);
                  setPending(null);
                  setMessage("Imported and saved.");
                } catch (e: any) {
                  setMessage(e.message);
                }
              }}
            >
              Replace with reviewed backup
            </button>
            <button onClick={() => setPending(null)}>Cancel</button>
          </div>
        )}
      </section>
    </div>
  );
}
