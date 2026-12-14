const { app, BrowserWindow, session } = require('electron');
const path = require('path');
const fs = require('fs');

function uniquePath(dir, name) {
  const base = path.basename(name, path.extname(name));
  const ext = path.extname(name);
  let candidate = path.join(dir, name);
  let i = 1;
  while (fs.existsSync(candidate)) {
    candidate = path.join(dir, `${base} (${i++})${ext}`);
  }
  return candidate;
}

function createWindow() {
  const win = new BrowserWindow({
    width: 1280,
    height: 860,
    minWidth: 900,
    minHeight: 600,
    backgroundColor: '#4c1d95',
    autoHideMenuBar: true,
    icon: path.join(__dirname, 'icon.png'),
    webPreferences: {
      contextIsolation: true,
      nodeIntegration: false
    }
  });
  win.loadFile(path.join(__dirname, 'index.html'));
}

app.whenReady().then(() => {
  session.defaultSession.on('will-download', (event, item) => {
    const downloads = app.getPath('downloads');
    try { fs.mkdirSync(downloads, { recursive: true }); } catch (e) {}
    item.setSavePath(uniquePath(downloads, item.getFilename()));
  });
  createWindow();
  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
  });
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});
