import { initializeApp } from 'https://www.gstatic.com/firebasejs/13.4.0/firebase-app.js';
import { connectAuthEmulator, getAuth, GoogleAuthProvider, onAuthStateChanged,
  reauthenticateWithPopup, signInWithPopup, signInWithEmailAndPassword,
  createUserWithEmailAndPassword, signOut } from 'https://www.gstatic.com/firebasejs/13.4.0/firebase-auth.js';
import { connectFunctionsEmulator, getFunctions, httpsCallable } from 'https://www.gstatic.com/firebasejs/13.4.0/firebase-functions.js';

const login = document.getElementById('login');
const approve = document.getElementById('confirm');
const remove = document.getElementById('delete');
const status = document.getElementById('status');
const local = ['localhost', '127.0.0.1'].includes(location.hostname);
const message = (text) => { status.textContent = text; };

async function configure() {
  if (local) {
    return { apiKey: 'emulator-only', projectId: 'demo-coach-lari', appId: 'emulator-web' };
  }
  const response = await fetch('/__/firebase/init.json');
  if (!response.ok) throw new Error('config');
  return response.json();
}

try {
  const app = initializeApp(await configure());
  const auth = getAuth(app);
  const functions = getFunctions(app, 'us-central1');
  const provider = new GoogleAuthProvider();
  if (local) {
    connectAuthEmulator(auth, 'http://127.0.0.1:9099');
    connectFunctionsEmulator(functions, '127.0.0.1', 5001);
    login.textContent = 'Masuk sebagai Pelari A (demo)';
  }

  async function demoLogin() {
    const email = 'pelari-a@example.test';
    const password = 'coach-lari-emulator-only';
    try {
      await signInWithEmailAndPassword(auth, email, password);
    } catch (error) {
      if (!['auth/user-not-found', 'auth/invalid-credential', 'auth/invalid-login-credentials'].includes(error.code)) throw error;
      await createUserWithEmailAndPassword(auth, email, password);
    }
  }

  onAuthStateChanged(auth, (user) => {
    approve.disabled = !user;
    remove.disabled = !user || !approve.checked;
    login.disabled = Boolean(user);
    if (user) message(`Masuk sebagai ${user.email ?? 'pengguna Coach Lari'}.`);
    else if (status.textContent === 'Memuat konfigurasi…') message('Masuk untuk memulai.');
  });
  approve.addEventListener('change', () => { remove.disabled = !auth.currentUser || !approve.checked; });
  login.addEventListener('click', async () => {
    login.disabled = true;
    try {
      if (local) await demoLogin();
      else await signInWithPopup(auth, provider);
    } catch {
      login.disabled = false;
      message('Google Login tidak dapat diselesaikan. Coba lagi.');
    }
  });
  remove.addEventListener('click', async () => {
    remove.disabled = true;
    try {
      if (local) await demoLogin();
      else await reauthenticateWithPopup(auth.currentUser, provider);
      await httpsCallable(functions, 'deleteCoachLariAccount')({});
      await signOut(auth);
      approve.checked = false;
      message('Akun, ringkasan, dan rute telah dihapus.');
    } catch {
      remove.disabled = !auth.currentUser || !approve.checked;
      message('Penghapusan belum terkonfirmasi. Masuk ulang dan coba lagi.');
    }
  });
} catch {
  message('Konfigurasi Firebase halaman ini belum tersedia.');
}
