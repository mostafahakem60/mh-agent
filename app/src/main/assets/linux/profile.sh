# MH Agent's shell setup (installed as /etc/profile.d/mhagent.sh by the app; changes are overwritten on update)
# Alpine's /etc/profile resets PATH: keep local binaries (~/.local/bin) and MH Agent's tools reachable.
export PATH="$HOME/.local/bin:$HOME/bin:$PATH"
export EDITOR="${EDITOR:-vi}"
alias ls='ls --color=auto'
alias grep='grep --color=auto'
# a compact, colourful prompt: mh-agent ~/folder ❯
if [ -n "$BASH_VERSION" ]; then
  PS1='\[\e[1;38;5;45m\]mh-agent\[\e[0m\] \[\e[38;5;110m\]\w\[\e[0m\] \[\e[38;5;245m\]❯\[\e[0m\] '
else
  PS1='mh-agent $PWD > '
fi
