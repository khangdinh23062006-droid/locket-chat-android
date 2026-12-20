const multer = require('multer');
const path = require('node:path');
const fs = require('node:fs');
const { randomUUID } = require('node:crypto');

const directory = path.resolve(__dirname, '../../', process.env.UPLOAD_DIR || 'uploads');
fs.mkdirSync(directory, { recursive: true });
const storage = multer.diskStorage({
    destination: directory,
    filename: (req, file, done) => {
        const extension = path.extname(file.originalname).toLowerCase();
        done(null, randomUUID() + (/^\.[a-z0-9]{1,12}$/.test(extension) ? extension : ''));
    }
});
const upload = multer({ storage, limits: { fileSize: 50 * 1024 * 1024, files: 1, fields: 20 } });
upload.directory = directory;
module.exports = upload;
