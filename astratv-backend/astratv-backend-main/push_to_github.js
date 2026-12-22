#!/usr/bin/env node

/**
 * AstraTV - Automated GitHub Push Script
 * Automatically prepares, commits, and pushes the backend code to GitHub for free cloud hosting (Render/Koyeb).
 */

const { execSync, spawn } = require('child_process');
const readline = require('readline');
const fs = require('fs');
const path = require('path');

const rl = readline.createInterface({
    input: process.stdin,
    output: process.stdout
});

function ask(question) {
    return new Promise(resolve => rl.question(question, ans => resolve(ans.trim())));
}

function run(cmd, inherit = false) {
    try {
        if (inherit) {
            execSync(cmd, { stdio: 'inherit' });
            return '';
        }
        return execSync(cmd, { stdio: ['pipe', 'pipe', 'pipe'] }).toString().trim();
    } catch (e) {
        if (inherit) throw e;
        return null;
    }
}

async function main() {
    console.log('\n======================================================');
    console.log('   🚀 AstraTV - Automated GitHub Deployment Tool');
    console.log('======================================================\n');

    // 1. Verify Git
    try {
        const gitVer = run('git --version');
        console.log(`[✓] Detected Git: ${gitVer}`);
    } catch (e) {
        console.error('❌ Error: Git is not installed or not in PATH.');
        console.error('👉 Please install Git from https://git-scm.com/downloads and try again.');
        process.exit(1);
    }

    // 2. Check / Setup Git user info if missing
    let userName = run('git config user.name');
    let userEmail = run('git config user.email');

    if (!userName) {
        userName = await ask('👤 Enter your Git Name or GitHub Username (press Enter for "AstraTV Dev"): ');
        if (!userName) userName = 'AstraTV Dev';
        run(`git config user.name "${userName}"`);
    }
    if (!userEmail) {
        userEmail = await ask('✉️  Enter your GitHub Email (press Enter for default): ');
        if (!userEmail) userEmail = 'dev@astratv.local';
        run(`git config user.email "${userEmail}"`);
    }

    // 3. Initialize Git if not initialized
    const isGitRepo = fs.existsSync(path.join(__dirname, '.git'));
    if (!isGitRepo) {
        console.log('\n[+] Initializing new Git repository...');
        run('git init', true);
        run('git branch -M main', true);
    } else {
        console.log('[✓] Git repository already initialized.');
        // Ensure default branch is main
        try { run('git branch -M main'); } catch (e) { }
    }

    // 4. Check Remote Origin
    let currentRemote = run('git remote get-url origin');
    let targetRemote = currentRemote;

    if (currentRemote) {
        console.log(`\n[✓] Existing remote origin found: ${currentRemote}`);
        const change = await ask('Do you want to use this repository? (Y/n): ');
        if (change.toLowerCase() === 'n') {
            targetRemote = null;
        }
    }

    if (!targetRemote) {
        console.log('\n📌 Enter your GitHub repository URL.');
        console.log('   Example: https://github.com/your-username/astratv-backend.git');
        targetRemote = await ask('GitHub Repository URL: ');

        if (!targetRemote) {
            console.error('\n❌ Error: Repository URL cannot be empty.');
            process.exit(1);
        }

        // Add or update remote origin
        if (currentRemote) {
            run(`git remote set-url origin "${targetRemote}"`, true);
        } else {
            run(`git remote add origin "${targetRemote}"`, true);
        }
        console.log(`[✓] Remote origin set to: ${targetRemote}`);
    }

    // 5. Stage Files
    console.log('\n📦 Staging project files (excluding node_modules, android, apk)...');
    run('git add .', true);

    // 6. Commit
    const commitMsg = `Deploy AstraTV backend - ${new Date().toLocaleString('en-IN')}`;
    console.log(`\n📝 Committing changes: "${commitMsg}"...`);
    try {
        run(`git commit -m "${commitMsg}"`, true);
    } catch (e) {
        console.log('[i] No new changes to commit, or working tree clean.');
    }

    // 7. Push to GitHub
    console.log('\n🚀 Pushing to GitHub (main branch)...');
    console.log('------------------------------------------------------');
    try {
        run('git push -u origin main', true);
        console.log('\n======================================================');
        console.log('   🎉 SUCCESS! Code pushed to GitHub successfully!');
        console.log('======================================================\n');
        console.log('👉 Next Steps for Free Hosting on Render:');
        console.log('1. Go to https://dashboard.render.com');
        console.log('2. Click "New +" -> "Web Service"');
        console.log(`3. Select your repository (${targetRemote})`);
        console.log('4. Build Command: npm install');
        console.log('5. Start Command: node server.js');
        console.log('6. Once deployed, copy your Render URL (e.g. https://your-app.onrender.com)');
        console.log('7. Enter it on your Android TV in Settings -> Backend Server!\n');
    } catch (e) {
        console.error('\n⚠️ Push failed. This usually happens if:');
        console.error('1. You need to log in to GitHub in the browser/terminal.');
        console.error('2. The remote repository already has files (e.g. README/License).');
        console.log('\nAttempting force sync with: git push -u origin main --force ...');
        const retry = await ask('Do you want to force push to overwrite with current code? (y/N): ');
        if (retry.toLowerCase() === 'y') {
            try {
                run('git push -u origin main --force', true);
                console.log('\n🎉 Force push succeeded!');
            } catch (err2) {
                console.error('\n❌ Push failed. Please check your GitHub credentials or permissions.');
            }
        }
    }

    rl.close();
}

main().catch(err => {
    console.error('Unexpected error:', err);
    rl.close();
});
