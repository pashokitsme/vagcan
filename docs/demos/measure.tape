Source docs/demos/common.tape
Set Columns 104
Set Rows 32
Output target/demo-frames/measure.mp4

Hide
Type "export PS1='$ ' && clear"
Enter
Sleep 300ms
Show

Type "vagcan measure --quiet --marks 0-60,0-100"
Enter
Wait+Screen@15s /DONE/
Sleep 2.5s
Type "q"
Sleep 600ms
