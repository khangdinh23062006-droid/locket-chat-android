const express = require('express');
const router = express.Router();
const chatController = require('../controllers/chat.controller');
const groupSettings = require('../controllers/group-settings.controller');
const verifyToken = require('../middlewares/auth.middleware');
const upload = require('../middlewares/upload.middleware');

router.get('/conversations', verifyToken, chatController.getConversations);
router.post('/direct', verifyToken, chatController.getOrCreateDirectChat);
router.post('/group', verifyToken, chatController.createGroupChat);
router.get('/groups/:conversationId/settings', verifyToken, groupSettings.getSettings);
router.put('/groups/:conversationId/name', verifyToken, groupSettings.rename);
router.post('/groups/:conversationId/members', verifyToken, groupSettings.addMember);
router.get('/conversations/:conversationId/messages', verifyToken, chatController.getMessages);
router.post('/conversations/:conversationId/read', verifyToken, chatController.markRead);
router.post('/messages', verifyToken, upload.single('file'), chatController.sendMessage);

const theme=require('../controllers/chat-theme.controller');
router.get('/conversations/:conversationId/theme',verifyToken,theme.get);
router.put('/conversations/:conversationId/theme',verifyToken,theme.set);
module.exports = router;
